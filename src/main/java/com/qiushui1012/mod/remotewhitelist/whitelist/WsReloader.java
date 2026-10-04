package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * WebSocket 订阅的公共骨架：事件类型过滤、重连退避与生命周期管理。
 *
 * <p>事件类型从文本消息中提取：消息若是 JSON，取 {@code type} 字段（没有时取
 * {@code event} 字段）；否则整条消息作为事件类型。事件列表为空时任意消息都触发。</p>
 *
 * <p>断线后可自动重连（由开关控制）。重连等待按指数退避：第 1 次在 0.5–1s 之间随机，
 * 此后每次翻倍，第 6 次起封顶在 30–60s 之间随机；重连成功后计数归零。</p>
 *
 * <p>具体连接由运行期可用的传输方式实现：Java 11+ 使用 JDK 的
 * {@code java.net.http.WebSocket}（{@link WebSocketReloader}），Java 8 使用
 * netty 的 WebSocket 客户端（{@link LegacyWebSocketReloader}）。</p>
 */
public abstract class WsReloader {

    protected static final Logger LOGGER = LogManager.getLogger(WsReloader.class);

    private final String url;
    private final String apiKey;
    private final Set<String> eventTypes;
    private final Runnable onEvent;
    private final boolean reconnect;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "RemoteWhitelist-WsReconnect");
        thread.setDaemon(true);
        return thread;
    });

    private volatile boolean closed;
    private int reconnectAttempt;
    @Nullable
    private ScheduledFuture<?> pendingReconnect;

    protected WsReloader(String url, String apiKey, List<String> eventTypes, boolean reconnect,
        Runnable onEvent) {
        this.url = url;
        this.apiKey = apiKey;
        this.eventTypes = Collections.unmodifiableSet(new HashSet<>(eventTypes));
        this.reconnect = reconnect;
        this.onEvent = onEvent;
    }

    protected final String url() {
        return this.url;
    }

    protected final String apiKey() {
        return this.apiKey;
    }

    protected final boolean isClosed() {
        return this.closed;
    }

    /** 异步建立连接；连接过程在后台线程进行，不阻塞调用方。 */
    public final void start() {
        this.scheduler.execute(this::connect);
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
    protected abstract void connect();

    /** 关闭底层连接。可安全地多次调用。 */
    protected abstract void abort();

    /** 连接（或重连）成功时调用，重置退避计数。 */
    protected final void onConnected() {
        this.reconnectAttempt = 0;
    }

    /** 连接断开或出错时调用，按配置安排一次重连。 */
    protected final void scheduleReconnect() {
        if (!this.reconnect) {
            return;
        }
        synchronized (this) {
            if (this.closed || this.pendingReconnect != null) {
                return;
            }
            this.reconnectAttempt++;
            long delayMillis = WsReloader.reconnectDelayMillis(this.reconnectAttempt);
            WsReloader.LOGGER.info(
                "Reconnecting to WebSocket {} in {} ms (attempt {})",
                this.url, delayMillis, this.reconnectAttempt);
            this.pendingReconnect = this.scheduler.schedule(() -> {
                synchronized (WsReloader.this) {
                    this.pendingReconnect = null;
                }
                this.connect();
            }, delayMillis, TimeUnit.MILLISECONDS);
        }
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

    /** 处理一条文本消息：匹配事件类型时触发一次刷新。 */
    protected final void handleMessage(String message) {
        String eventType = WsReloader.extractEventType(message);
        if (eventType == null) {
            return;
        }
        if (!this.eventTypes.isEmpty() && !this.eventTypes.contains(eventType)) {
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
            if (type == null) {
                type = object.get("event");
            }
            return type != null && type.isJsonPrimitive() ? type.getAsString() : trimmed;
        } catch (JsonParseException e) {
            return trimmed;
        }
    }
}
