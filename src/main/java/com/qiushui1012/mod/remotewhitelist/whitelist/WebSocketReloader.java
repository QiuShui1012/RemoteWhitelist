//#if JAVA >= 11

package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;

/** 通过 JDK 客户端异步订阅白名单更新事件。 */
final class WebSocketReloader extends WsReloader {

    private static final long CONNECT_TIMEOUT_SECONDS = 15;

    private final HttpClient http;

    @Nullable
    private volatile WebSocket webSocket;

    WebSocketReloader(Settings settings, Runnable onEvent) {
        super(settings, onEvent);
        this.http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(WebSocketReloader.CONNECT_TIMEOUT_SECONDS))
            .build();
    }

    @Override
    protected void connect(URI uri) {
        WebSocket.Builder builder = this.http.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(WebSocketReloader.CONNECT_TIMEOUT_SECONDS));
        String apiKey = this.apiKey();
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        WebSocketReloader.LOGGER.info("Connecting to WebSocket {}", uri.getHost());
        builder.buildAsync(uri, new Listener())
            .orTimeout(WebSocketReloader.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((webSocket, throwable) -> {
                if (this.isClosed()) {
                    if (webSocket != null) {
                        webSocket.abort();
                    }
                    return;
                }
                if (throwable != null) {
                    WebSocketReloader.LOGGER.warn(
                        "Failed to connect to WebSocket {}: {}", uri.getHost(), throwable.toString());
                    this.scheduleReconnect();
                    return;
                }
                this.webSocket = webSocket;
                this.onConnected();
                WebSocketReloader.LOGGER.info("Connected to WebSocket {}", uri.getHost());
            });
    }

    @Override
    protected void abort() {
        WebSocket socket = this.webSocket;
        this.webSocket = null;
        if (socket != null) {
            socket.abort();
        }
    }

    private final class Listener implements WebSocket.Listener {

        @Override
        public void onOpen(WebSocket webSocket) {
            webSocket.request(1);
        }

        @Override
        @Nullable
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            webSocket.request(1);
            WebSocketReloader.this.handleMessage(data.toString());
            return null;
        }

        @Override
        @Nullable
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            WebSocketReloader.LOGGER.warn("Whitelist WebSocket closed ({} {})", statusCode, reason);
            WebSocketReloader.this.scheduleReconnect();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            WebSocketReloader.LOGGER.warn("Whitelist WebSocket error", error);
            WebSocketReloader.this.scheduleReconnect();
        }
    }
}
//#endif
