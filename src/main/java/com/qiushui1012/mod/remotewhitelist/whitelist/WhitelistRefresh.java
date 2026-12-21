package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.qiushui1012.mod.remotewhitelist.whitelist.WhitelistFormat.FormatException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

/**
 * 在后台拉取并解析白名单，刷新失败时从最近一次成功的缓存恢复。
 * 所有目标版本共用 Java 8 支持的 {@link HttpURLConnection}。
 */
public final class WhitelistRefresh {

    private static final Logger LOGGER = LogManager.getLogger(WhitelistRefresh.class);
    private static final int CONNECT_TIMEOUT_MILLIS = 30_000;
    private static final int READ_TIMEOUT_MILLIS = 30_000;

    /** 刷新任务只读取平台配置中的 HTTP 请求、解析模板和轮询设置。 */
    public interface Settings {
        /** 配置开关打开且已提供白名单地址时返回 true。 */
        boolean enabled();

        String url();

        String format();

        int pollIntervalSeconds();
    }

    private final Settings config;
    private final RemoteWhitelistStore store;
    private final UuidLookup resolver;
    private final AtomicBoolean running = new AtomicBoolean();
    @Nullable
    private ScheduledExecutorService scheduler;
    private final AtomicBoolean lastSucceeded = new AtomicBoolean();
    private final AtomicBoolean degraded = new AtomicBoolean();
    private volatile String lastError = "";

    public WhitelistRefresh(Settings config, RemoteWhitelistStore store, UuidLookup resolver) {
        this.config = config;
        this.store = store;
        this.resolver = resolver;
    }

    public RemoteWhitelistStore store() {
        return this.store;
    }

    /** 加载磁盘缓存并在工作线程上启动首次拉取。 */
    public void start() {
        if (!this.running.compareAndSet(false, true)) {
            return;
        }
        if (this.config.enabled()) {
            this.store.loadFromCache();
            this.refreshNow();
            int interval = this.config.pollIntervalSeconds();
            if (interval > 0) {
                ScheduledExecutorService periodic = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread thread = new Thread(r, "RemoteWhitelist-Refresh");
                    thread.setDaemon(true);
                    return thread;
                });
                this.scheduler = periodic;
                periodic.scheduleWithFixedDelay(this::fetchSafe, interval, interval, TimeUnit.SECONDS);
                WhitelistRefresh.LOGGER.info(
                    "Remote whitelist scheduled to refresh every {} seconds", interval);
            }
        }
    }

    /** 停止周期刷新。可安全地多次调用。 */
    public void stop() {
        if (!this.running.compareAndSet(true, false)) {
            return;
        }
        ScheduledExecutorService current = this.scheduler;
        this.scheduler = null;
        if (current != null) {
            current.shutdownNow();
        }
    }

    /** 在后台线程上触发一次刷新，不阻塞调用方线程；供 reload 命令使用。 */
    public void refreshNow() {
        Thread thread = new Thread(this::fetchSafe, "RemoteWhitelist-Reload");
        thread.setDaemon(true);
        thread.start();
    }

    private void fetchSafe() {
        if (!this.running.get() || !this.config.enabled()) {
            return;
        }
        try {
            this.fetch();
        } catch (RuntimeException e) {
            this.lastSucceeded.set(false);
            this.lastError = e.toString();
            WhitelistRefresh.LOGGER.error("Unexpected error while fetching remote whitelist", e);
        }
    }

    private void fetch() {
        final String body;
        try {
            body = WhitelistRefresh.download(this.config.url());
        } catch (IOException e) {
            this.lastSucceeded.set(false);
            String message = "Failed to fetch remote whitelist: " + e;
            this.lastError = message;
            WhitelistRefresh.LOGGER.warn(message);
            this.degradeOrClear();
            return;
        }
        final List<PlayerIdentity> parsed;
        try {
            parsed = this.parseBody(body);
        } catch (JsonParseException | FormatException e) {
            this.lastSucceeded.set(false);
            String message = "Failed to parse remote whitelist: " + e.getMessage();
            this.lastError = message;
            WhitelistRefresh.LOGGER.warn(message);
            this.degradeOrClear();
            return;
        }
        this.degraded.set(false);
        this.store.replaceAll(parsed, true);
        this.lastError = "";
        this.lastSucceeded.set(true);
        WhitelistRefresh.LOGGER.info("Remote whitelist updated: {} entries", parsed.size());
    }

    /** 从磁盘加载上一次成功的结果；没有则清空白名单。 */
    private void degradeOrClear() {
        boolean hadCache = this.store.loadFromCache();
        if (!hadCache) {
            this.degraded.set(false);
            this.store.replaceAll(Collections.emptyList(), true);
            WhitelistRefresh.LOGGER.warn("No cached remote whitelist available; whitelist emptied");
        } else {
            this.degraded.set(true);
            WhitelistRefresh.LOGGER.warn(
                "Degraded to the last cached remote whitelist ({} entries)", this.store.size());
        }
    }

    private static String download(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(WhitelistRefresh.CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(WhitelistRefresh.READ_TIMEOUT_MILLIS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + status);
            }
            try (InputStream stream = connection.getInputStream()) {
                return WhitelistRefresh.readAll(stream);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read = stream.read(chunk);
        while (read != -1) {
            buffer.write(chunk, 0, read);
            read = stream.read(chunk);
        }
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    private List<PlayerIdentity> parseBody(String body) throws JsonParseException, FormatException {
        JsonElement data = JsonParser.parseString(body);
        WhitelistFormat format = WhitelistFormat.compile(this.config.format());
        List<WhitelistFormat.Entry> rawEntries = format.collectRaw(data);
        if (format.hasUuidPlaceholder()) {
            // 显式声明 UUID 的模板不允许回退到仅按名字匹配。
            List<PlayerIdentity> out = new ArrayList<>();
            for (WhitelistFormat.Entry entry : rawEntries) {
                UUID uuid = entry.uuid();
                if (uuid == null) {
                    WhitelistRefresh.LOGGER.warn(
                        "Dropping {} from remote whitelist: format requires <uuid> but the data did not provide one",
                        entry.name());
                    continue;
                }
                out.add(new PlayerIdentity(entry.name(), uuid));
            }
            return out;
        }
        List<String> names = new ArrayList<>();
        for (WhitelistFormat.Entry entry : rawEntries) {
            names.add(entry.name());
        }
        Map<String, UUID> resolved = this.resolver.resolve(names);
        List<PlayerIdentity> out = new ArrayList<>();
        for (String name : names) {
            UUID uuid = resolved.get(name);
            if (uuid == null) {
                WhitelistRefresh.LOGGER.warn(
                    "Dropping {} from remote whitelist: no uuid could be resolved", name);
                continue;
            }
            out.add(new PlayerIdentity(name, uuid));
        }
        return out;
    }

    /** 供 {@code status} 子命令使用的当前状态快照。 */
    public Status status() {
        return new Status(this.store.size(), this.degraded.get(), this.lastSucceeded.get(), this.lastError);
    }

    /** 命令查询时的条目数量、缓存来源和最近一次刷新结果。 */
    public static final class Status {
        public final int size;
        public final boolean degraded;
        public final boolean lastSucceeded;
        public final String lastError;

        private Status(int size, boolean degraded, boolean lastSucceeded, String lastError) {
            this.size = size;
            this.degraded = degraded;
            this.lastSucceeded = lastSucceeded;
            this.lastError = lastError;
        }
    }
}
