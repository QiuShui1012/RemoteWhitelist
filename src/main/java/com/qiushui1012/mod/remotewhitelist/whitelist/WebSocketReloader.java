//#if JAVA >= 11

package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import io.netty.buffer.ByteBufUtil;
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
            builder.header("X-API-Key", apiKey);
        }
        WebSocketReloader.LOGGER.info("Connecting to WebSocket {}", uri.getHost());
        builder.buildAsync(uri, new Listener())
            .orTimeout(WebSocketReloader.CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .whenComplete((socket, error) -> {
                if (error == null) {
                    this.connected(socket, uri.getHost());
                } else if (!this.isClosed()) {
                    WebSocketReloader.LOGGER.warn("Failed to connect to WebSocket {}: {}", uri.getHost(), error.toString());
                    this.scheduleReconnect();
                }
            });
    }

    private synchronized void connected(WebSocket socket, String host) {
        // 与 close() 共用锁，避免停服后才将刚建立的连接保存到字段中。
        if (this.isClosed()) {
            socket.abort();
            return;
        }
        this.webSocket = socket;
        if (socket.isInputClosed() || socket.isOutputClosed()) {
            this.disconnected(socket);
            return;
        }
        WebSocketReloader.LOGGER.info("Connected to WebSocket {}", host);
        this.onConnected(message -> socket.sendText(message, true)
            .whenComplete((sent, failure) -> this.subscriptionSent(socket, failure)));
    }

    private synchronized void subscriptionSent(WebSocket socket, @Nullable Throwable failure) {
        if (this.webSocket != socket || this.isClosed()) {
            return;
        }
        if (failure == null) {
            this.resetReconnectDelay();
        } else {
            WebSocketReloader.LOGGER.warn("Failed to subscribe to whitelist WebSocket", failure);
            socket.abort();
            this.disconnected(socket);
        }
    }

    private synchronized void disconnected(WebSocket socket) {
        // 发送失败和断线回调可能先后到达，只有首次断开当前连接时才安排重连。
        if (this.webSocket == socket) {
            this.webSocket = null;
            this.scheduleReconnect();
        }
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

        private StringBuilder buffer = new StringBuilder();
        private int messageBytes;

        @Override
        @Nullable
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            int bytes = ByteBufUtil.utf8Bytes(data);
            if (bytes > WsReloader.MAX_MESSAGE_BYTES - this.messageBytes) {
                this.buffer = new StringBuilder();
                WebSocketReloader.LOGGER.warn("WebSocket message exceeds {} bytes", WsReloader.MAX_MESSAGE_BYTES);
                webSocket.abort();
                WebSocketReloader.this.disconnected(webSocket);
                return null;
            }
            this.messageBytes += bytes;
            this.buffer.append(data);
            if (last) {
                String message = this.buffer.toString();
                this.buffer = new StringBuilder();
                this.messageBytes = 0;
                WebSocketReloader.this.handleMessage(message);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        @Nullable
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            WebSocketReloader.LOGGER.warn("Whitelist WebSocket closed ({} {})", statusCode, reason);
            WebSocketReloader.this.disconnected(webSocket);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            WebSocketReloader.LOGGER.warn("Whitelist WebSocket error", error);
            WebSocketReloader.this.disconnected(webSocket);
        }
    }
}
//#endif
