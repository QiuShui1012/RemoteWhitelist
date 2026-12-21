//#if JAVA >= 11

package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

/**
 * Java 11+ 上的 {@link WsReloader} 实现，基于 JDK 自带的 {@code java.net.http.WebSocket}。
 *
 * <p>Java 8 没有 {@code java.net.http}，那些节点改用 netty 的 WebSocket 客户端
 * （{@link LegacyWebSocketReloader}）。本文件在 Java 8 节点上会被预处理掉。</p>
 */
public final class WebSocketReloader extends WsReloader {

    private static final long CONNECT_TIMEOUT_SECONDS = 15;

    private final HttpClient http;

    @Nullable
    private volatile WebSocket webSocket;

    public WebSocketReloader(String url, String apiKey, List<String> eventTypes, boolean reconnect,
        Runnable onEvent) {
        super(url, apiKey, eventTypes, reconnect, onEvent);
        this.http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(WebSocketReloader.CONNECT_TIMEOUT_SECONDS))
            .build();
    }

    @Override
    protected void connect() {
        if (this.isClosed()) {
            return;
        }
        WebSocket.Builder builder = this.http.newWebSocketBuilder()
            .connectTimeout(Duration.ofSeconds(WebSocketReloader.CONNECT_TIMEOUT_SECONDS));
        String apiKey = this.apiKey();
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        WebSocketReloader.LOGGER.info("Connecting to WebSocket {}", this.url());
        builder.buildAsync(URI.create(this.url()), new Listener())
            .orTimeout(WebSocketReloader.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((webSocket, throwable) -> {
                if (this.isClosed()) {
                    return;
                }
                if (throwable != null) {
                    WebSocketReloader.LOGGER.warn(
                        "Failed to connect to WebSocket {}: {}", this.url(), throwable.toString());
                    this.scheduleReconnect();
                    return;
                }
                this.webSocket = webSocket;
                this.onConnected();
                WebSocketReloader.LOGGER.info("Connected to WebSocket {}", this.url());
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
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            webSocket.request(1);
            WebSocketReloader.this.handleMessage(data.toString());
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            WebSocketReloader.LOGGER.warn(
                "WebSocket {} closed ({} {})", WebSocketReloader.this.url(), statusCode, reason);
            WebSocketReloader.this.scheduleReconnect();
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            WebSocketReloader.LOGGER.warn(
                "WebSocket {} error: {}", WebSocketReloader.this.url(), error.toString());
            WebSocketReloader.this.scheduleReconnect();
        }
    }
}
//#endif
