package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 订阅一个 WebSocket 服务端，收到配置内的事件时触发一次白名单刷新。
 *
 * <p>事件类型从文本消息中提取：消息若是 JSON，取 {@code type} 字段（没有时取
 * {@code event} 字段）；否则整条消息作为事件类型。事件列表为空时任意消息都触发。</p>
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

    public WebSocketReloader(String url, String apiKey, List<String> eventTypes, boolean reconnect,
        Runnable onEvent) {
        this.url = url;
        this.apiKey = apiKey;
        this.eventTypes = Set.copyOf(eventTypes);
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
        }
        WebSocketReloader.LOGGER.info("Connecting to WebSocket {}", this.url);
        builder.buildAsync(URI.create(this.url), new Listener())
            .orTimeout(CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((webSocket, throwable) -> {
                if (this.closed) {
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
            if (type == null) {
                type = object.get("event");
            }
            return type != null && type.isJsonPrimitive() ? type.getAsString() : trimmed;
        } catch (JsonSyntaxException e) {
            return trimmed;
        }
    }

    private final class Listener implements WebSocket.Listener {

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            webSocket.request(1);
            WebSocketReloader.this.handleMessage(data.toString());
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
