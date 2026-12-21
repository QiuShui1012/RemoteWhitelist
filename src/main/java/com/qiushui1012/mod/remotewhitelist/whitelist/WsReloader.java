package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

/**
 * 按事件类型过滤 WebSocket 消息，并在断线后按配置重连。
 * 两种客户端共用订阅格式和过滤规则，避免重连或更换游戏版本后订阅不同的事件。
 */
public abstract class WsReloader {

    protected static final Logger LOGGER = LogManager.getLogger(WsReloader.class);
    protected static final int MAX_MESSAGE_BYTES = 65_536;

    /** 每次重连复用同一份只读设置，避免在后台线程读取平台的配置对象。 */
    public static final class Settings {
        private final String url;
        private final String apiKey;
        private final Set<String> eventTypes;
        private final boolean subscribe;
        private final boolean reconnect;

        public Settings(String url, String apiKey, List<? extends String> eventTypes, boolean subscribe,
            boolean reconnect) {
            this.url = url.trim();
            this.apiKey = apiKey.trim();
            this.eventTypes = Collections.unmodifiableSet(new LinkedHashSet<>(eventTypes));
            this.subscribe = subscribe;
            this.reconnect = reconnect;
        }

        public boolean enabled() {
            return !this.url.isEmpty();
        }
    }

    private final Settings settings;
    private final Runnable onEvent;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "RemoteWhitelist-WsReconnect");
        thread.setDaemon(true);
        return thread;
    });

    private volatile boolean closed;
    private int reconnectAttempt;
    @Nullable
    private ScheduledFuture<?> pendingReconnect;

    WsReloader(Settings settings, Runnable onEvent) {
        this.settings = settings;
        this.onEvent = onEvent;
    }

    /** Java 8 使用游戏自带的 Netty；较新版本使用 JDK 的 WebSocket 客户端。 */
    public static WsReloader create(Settings settings, Runnable onEvent) {
        //#if JAVA >= 11
        return new WebSocketReloader(settings, onEvent);
        //#else
        //$$ return new LegacyWebSocketReloader(settings, onEvent);
        //#endif
    }

    protected final String apiKey() {
        return this.settings.apiKey;
    }

    protected final boolean isClosed() {
        return this.closed;
    }

    /** 异步建立连接；连接过程在后台线程进行，不阻塞调用方。 */
    public final void start() {
        this.scheduler.execute(this::tryConnect);
    }

    /** 关闭连接并停止重连。可安全地多次调用。 */
    public final void close() {
        ScheduledFuture<?> pending;
        synchronized (this) {
            this.closed = true;
            pending = this.pendingReconnect;
            this.pendingReconnect = null;
        }
        if (pending != null) {
            pending.cancel(false);
        }
        this.scheduler.shutdownNow();
        this.abort();
    }

    /** 建立连接。在后台线程上调用，可以阻塞。 */
    protected abstract void connect(URI uri) throws IOException, InterruptedException;

    private void tryConnect() {
        if (this.closed) {
            return;
        }
        try {
            URI uri = new URI(this.settings.url);
            if (uri.getHost() == null || !("ws".equalsIgnoreCase(uri.getScheme())
                || "wss".equalsIgnoreCase(uri.getScheme()))) {
                WsReloader.LOGGER.warn("Invalid wsUrl: expected a ws:// or wss:// address with a host");
                return;
            }
            this.connect(uri);
        } catch (URISyntaxException e) {
            WsReloader.LOGGER.warn("Invalid wsUrl at index {}: {}", e.getIndex(), e.getReason());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException e) {
            WsReloader.LOGGER.warn("Failed to connect to the whitelist WebSocket", e);
            this.scheduleReconnect();
        }
    }

    /** 关闭底层连接。可安全地多次调用。 */
    protected abstract void abort();

    /** 每次握手后都要重新订阅。省略 events 表示订阅全部事件。 */
    protected final synchronized void onConnected(Consumer<String> sendText) {
        if (this.closed) {
            return;
        }
        if (!this.settings.subscribe) {
            this.resetReconnectDelay();
            return;
        }
        JsonObject message = new JsonObject();
        message.addProperty("type", "subscribe");
        if (!this.settings.eventTypes.isEmpty()) {
            JsonArray events = new JsonArray();
            this.settings.eventTypes.forEach(events::add);
            message.add("events", events);
        }
        sendText.accept(message.toString());
    }

    /** 启用订阅时，握手后仍可能发送失败，只有写入成功才重置退避。 */
    protected final synchronized void resetReconnectDelay() {
        this.reconnectAttempt = 0;
    }

    /** 连接断开或出错时调用，按配置安排一次重连。 */
    protected final void scheduleReconnect() {
        if (!this.settings.reconnect) {
            return;
        }
        synchronized (this) {
            if (this.closed || this.pendingReconnect != null) {
                return;
            }
            this.reconnectAttempt++;
            long delayMillis = WsReloader.reconnectDelayMillis(this.reconnectAttempt);
            WsReloader.LOGGER.info(
                "Reconnecting to whitelist WebSocket in {} ms (attempt {})", delayMillis, this.reconnectAttempt);
            this.pendingReconnect = this.scheduler.schedule(() -> {
                synchronized (WsReloader.this) {
                    this.pendingReconnect = null;
                }
                this.tryConnect();
            }, delayMillis, TimeUnit.MILLISECONDS);
        }
    }

    private static long reconnectDelayMillis(int attempt) {
        if (attempt >= 6) {
            return ThreadLocalRandom.current().nextLong(30_000L, 60_001L);
        }
        long base = 500L << (attempt - 1);
        return ThreadLocalRandom.current().nextLong(base, base * 2 + 1);
    }

    /** 处理一条文本消息：匹配事件类型时触发一次刷新。 */
    protected final synchronized void handleMessage(String message) {
        if (this.closed) {
            return;
        }
        String eventType = WsReloader.extractEventType(message);
        if (eventType == null) {
            return;
        }
        if (!this.settings.eventTypes.isEmpty() && !this.settings.eventTypes.contains(eventType)) {
            return;
        }
        WsReloader.LOGGER.info(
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
                String name = type.getAsString();
                if ("subscribed".equals(name) || "pong".equals(name)) {
                    return null;
                }
                if ("error".equals(name)) {
                    WsReloader.LOGGER.warn("Whitelist WebSocket server reported an error");
                    return null;
                }
                if ("event".equals(name) && event != null && event.isJsonPrimitive()) {
                    return event.getAsString();
                }
                return name;
            }
            return event != null && event.isJsonPrimitive() ? event.getAsString() : trimmed;
        } catch (JsonParseException e) {
            WsReloader.LOGGER.debug("Treating a non-JSON WebSocket event as text: {}", e.getMessage());
            return trimmed;
        }
    }
}
