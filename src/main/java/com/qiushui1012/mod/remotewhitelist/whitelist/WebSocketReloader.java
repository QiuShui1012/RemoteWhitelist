package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 订阅一个 WebSocket 服务端，收到配置内的事件时触发一次白名单刷新。
 *
 * <p>配置了 API Key 时同时发送 {@code Authorization: Bearer <key>} 与 {@code X-API-Key: <key>} 头；
 * 可选在建连后发送 {@code {"type":"subscribe","events":[...]}} 订阅帧（事件列表为空时省略
 * {@code events} 字段）。</p>
 *
 * <p>事件类型从文本消息中提取：消息若是 JSON，当 {@code type} 为 {@code "event"} 且存在
 * {@code event} 字段时取 {@code event} 字段，否则取 {@code type} 字段（没有 {@code type} 时取
 * {@code event} 字段）；忽略 {@code pong}/{@code error} 控制帧（{@code error} 记录警告）；
 * 非 JSON 文本整条作为事件类型。事件列表为空时任意非控制消息都触发。</p>
 *
 * <p>断线后可自动重连（由开关控制）。重连等待按指数退避：第 1 次在 0.5–1s 之间随机，
 * 此后每次翻倍，第 6 次起封顶在 30–60s 之间随机；重连成功后计数归零。</p>
 */
public final class WebSocketReloader {

    private static final Logger LOGGER = LoggerFactory.getLogger(WebSocketReloader.class);
    private static final long CONNECT_TIMEOUT_SECONDS = 15;

    private final String url;
    private final String apiKey;
    private final Set<String> eventTypes;
    private final boolean subscribe;
    private final Runnable onEvent;
    private final boolean reconnect;
    private final HttpClient http;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "RemoteWhitelist-WsReconnect");
        thread.setDaemon(true);
        return thread;
    });

    @Nullable
    private volatile WebSocket webSocket;
    private volatile boolean closed;
    private int reconnectAttempt;
    @Nullable
    private ScheduledFuture<?> pendingReconnect;

    public WebSocketReloader(String url, String apiKey, List<String> eventTypes, boolean subscribe,
        boolean reconnect, Runnable onEvent) {
        this.url = url;
        this.apiKey = apiKey;
        this.eventTypes = Collections.unmodifiableSet(new LinkedHashSet<>(eventTypes));
        this.subscribe = subscribe;
        this.reconnect = reconnect;
        this.onEvent = onEvent;
        this.http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS))
            .build();
    }

    /** 异步建立连接；连接过程在后台线程进行，不阻塞调用方。 */
    public void start() {
        this.connect();
    }

    /** 关闭连接并停止重连。可安全地多次调用。 */
    public void close() {
        synchronized (this) {
            this.closed = true;
            ScheduledFuture<?> pending = this.pendingReconnect;
            this.pendingReconnect = null;
            if (pending != null) {
                pending.cancel(false);
            }
        }
        this.scheduler.shutdownNow();
        WebSocket socket = this.webSocket;
        this.webSocket = null;
        if (socket != null) {
            socket.abort();
        }
    }

    private void connect() {
        if (this.closed) {
            return;
        }
        WebSocket.Builder builder = this.http.newWebSocketBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(CONNECT_TIMEOUT_SECONDS));
        if (!this.apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + this.apiKey);
            builder.header("X-API-Key", this.apiKey);
        }
        WebSocketReloader.LOGGER.info("Connecting to WebSocket {}", this.url);
        builder.buildAsync(URI.create(this.url), new Listener())
            .orTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((webSocket, throwable) -> {
                if (this.closed) {
                    if (webSocket != null) {
                        webSocket.abort();
                    }
                    return;
                }
                if (throwable != null) {
                    WebSocketReloader.LOGGER.warn(
                        "Failed to connect to WebSocket {}: {}", this.url, throwable.toString());
                    this.scheduleReconnect();
                    return;
                }
                this.webSocket = webSocket;
                this.reconnectAttempt = 0;
                WebSocketReloader.LOGGER.info("Connected to WebSocket {}", this.url);
            });
    }

    private synchronized void scheduleReconnect() {
        if (this.closed || !this.reconnect) {
            return;
        }
        if (this.pendingReconnect != null) {
            return;
        }
        this.reconnectAttempt++;
        long delayMillis = reconnectDelayMillis(this.reconnectAttempt);
        WebSocketReloader.LOGGER.info(
            "Reconnecting to WebSocket {} in {} ms (attempt {})", this.url, delayMillis, this.reconnectAttempt);
        this.pendingReconnect = this.scheduler.schedule(() -> {
            synchronized (WebSocketReloader.this) {
                this.pendingReconnect = null;
            }
            this.connect();
        }, delayMillis, TimeUnit.MILLISECONDS);
    }

    private static long reconnectDelayMillis(int attempt) {
        if (attempt >= 6) {
            // 第 6 次及以后封顶：30–60s 随机
            return ThreadLocalRandom.current().nextLong(30_000L, 60_001L);
        }
        // 第 n 次（1..5）：[0.5s·2^(n-1), 1s·2^(n-1)]
        long base = 500L << (attempt - 1);
        return ThreadLocalRandom.current().nextLong(base, base * 2 + 1);
    }

    private String buildSubscribeMessage() {
        JsonObject message = new JsonObject();
        message.addProperty("type", "subscribe");
        if (!this.eventTypes.isEmpty()) {
            JsonArray events = new JsonArray();
            for (String eventType : this.eventTypes) {
                events.add(eventType);
            }
            message.add("events", events);
        }
        return message.toString();
    }

    private boolean matches(String eventType) {
        return this.eventTypes.isEmpty() || this.eventTypes.contains(eventType);
    }

    private void handleMessage(String message) {
        String eventType = WebSocketReloader.extractEventType(message);
        if (eventType == null) {
            return;
        }
        if (!this.matches(eventType)) {
            return;
        }
        WebSocketReloader.LOGGER.info(
            "WebSocket event '{}' received, triggering a whitelist reload", eventType);
        this.onEvent.run();
    }

    @Nullable
    private static String extractEventType(String message) {
        String trimmed = message.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (!trimmed.startsWith("{")) {
            return trimmed;
        }
        try {
            JsonElement parsed = JsonParser.parseString(trimmed);
            if (!parsed.isJsonObject()) {
                return trimmed;
            }
            JsonObject object = parsed.getAsJsonObject();
            JsonElement type = object.get("type");
            JsonElement event = object.get("event");
            if (type != null && type.isJsonPrimitive()) {
                String typeValue = type.getAsString();
                if ("pong".equals(typeValue)) {
                    return null;
                }
                if ("error".equals(typeValue)) {
                    JsonElement error = object.get("error");
                    WebSocketReloader.LOGGER.warn("WebSocket server reported error: {}",
                        error != null && error.isJsonPrimitive() ? error.getAsString() : trimmed);
                    return null;
                }
                if (event != null && event.isJsonPrimitive() && "event".equals(typeValue)) {
                    return event.getAsString();
                }
                return typeValue;
            }
            if (event != null && event.isJsonPrimitive()) {
                return event.getAsString();
            }
            return trimmed;
        } catch (JsonSyntaxException e) {
            return trimmed;
        }
    }

    private final class Listener implements WebSocket.Listener {

        private final StringBuilder textBuffer = new StringBuilder();

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
            if (WebSocketReloader.this.subscribe) {
                String payload = WebSocketReloader.this.buildSubscribeMessage();
                webSocket.sendText(payload, true)
                    .exceptionally(throwable -> {
                        WebSocketReloader.LOGGER.warn(
                            "Failed to send subscribe message to WebSocket {}: {}",
                            WebSocketReloader.this.url, throwable.toString());
                        return null;
                    });
            }
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            this.textBuffer.append(data);
            if (last) {
                String fullMessage = this.textBuffer.toString();
                this.textBuffer.setLength(0);
                WebSocketReloader.this.handleMessage(fullMessage);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            WebSocketReloader.LOGGER.warn(
                "WebSocket {} closed ({} {})", WebSocketReloader.this.url, statusCode, reason);
            WebSocketReloader.this.scheduleReconnect();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            WebSocketReloader.LOGGER.warn(
                "WebSocket {} error: {}", WebSocketReloader.this.url, error.toString());
            WebSocketReloader.this.scheduleReconnect();
        }
    }
}
