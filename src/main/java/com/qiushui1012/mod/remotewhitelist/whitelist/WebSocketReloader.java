package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletionStage;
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
 * {@code event} 字段）；否则整条消息作为事件类型。事件列表为空时任意消息都触发。
 * 连接失败或断开只记录日志，不自动重连。</p>
 */
public final class WebSocketReloader {

    private static final Logger LOGGER = LoggerFactory.getLogger(WebSocketReloader.class);

    private final String url;
    private final String apiKey;
    private final Set<String> eventTypes;
    private final Runnable onEvent;
    private final HttpClient http;

    @Nullable
    private WebSocket webSocket;

    public WebSocketReloader(String url, String apiKey, List<String> eventTypes, Runnable onEvent) {
        this.url = url;
        this.apiKey = apiKey;
        this.eventTypes = Set.copyOf(eventTypes);
        this.onEvent = onEvent;
        this.http = HttpClient.newBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(15))
            .build();
    }

    /** 异步建立连接；连接过程在后台线程进行，不阻塞调用方。 */
    public void start() {
        WebSocket.Builder builder = this.http.newWebSocketBuilder()
            .connectTimeout(java.time.Duration.ofSeconds(15));
        if (!this.apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + this.apiKey);
        }
        WebSocketReloader.LOGGER.info("Connecting to WebSocket {}", this.url);
        builder.buildAsync(URI.create(this.url), new Listener())
            .orTimeout(15, TimeUnit.SECONDS)
            .whenComplete((webSocket, throwable) -> {
                if (throwable != null) {
                    WebSocketReloader.LOGGER.warn(
                        "Failed to connect to WebSocket {}: {}", this.url, throwable.toString());
                    return;
                }
                this.webSocket = webSocket;
                WebSocketReloader.LOGGER.info("Connected to WebSocket {}", this.url);
            });
    }

    /** 关闭连接。可安全地多次调用。 */
    public void close() {
        WebSocket socket = this.webSocket;
        this.webSocket = null;
        if (socket != null) {
            socket.abort();
        }
    }

    private boolean matches(String eventType) {
        return this.eventTypes.isEmpty() || this.eventTypes.contains(eventType);
    }

    private void handleMessage(String message) {
        String eventType = extractEventType(message);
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
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            webSocket.request(1);
            WebSocketReloader.this.handleMessage(data.toString());
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            WebSocketReloader.LOGGER.warn(
                "WebSocket {} closed ({} {})", WebSocketReloader.this.url, statusCode, reason);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            WebSocketReloader.LOGGER.warn(
                "WebSocket {} error: {}", WebSocketReloader.this.url, error.toString());
        }
    }
}
