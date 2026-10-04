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
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.qiushui1012.mod.remotewhitelist.whitelist.WhitelistFormat.FormatException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 从配置的 url 拉取白名单数据，用配置的格式解析它，并让
 * {@link RemoteWhitelistStore} 保持最新。
 *
 * <p>失败时的行为：当拉取或解析失败且磁盘上存在先前成功的结果时，把它作为兜底加载
 * （记录警告日志）；没有任何缓存数据时，远程白名单被置空。失败的刷新从不抛异常。
 *
 * <p>传输使用 {@link HttpURLConnection}：这是 Java 8 上唯一可用的 HTTP 客户端，
 * 因此在所有目标版本上行为一致（{@code java.net.http} 需要 Java 11）。
 */
public final class RemoteWhitelistManager {

    private static final Logger LOGGER = LogManager.getLogger(RemoteWhitelistManager.class);
    private static final int CONNECT_TIMEOUT_MILLIS = 30_000;
    private static final int READ_TIMEOUT_MILLIS = 30_000;

    /** 注入的配置访问器，使本类不依赖 MC 类。 */
    public interface ConfigAccess {
        boolean enabled();

        String url();

        String format();

        int pollIntervalSeconds();

        @Nullable
        java.nio.file.Path cacheFile();
    }

    private final ConfigAccess config;
    private final RemoteWhitelistStore store;
    private final UuidLookup resolver;
    private final AtomicBoolean running = new AtomicBoolean();
    @Nullable
    private ScheduledExecutorService scheduler;
    private final AtomicLong lastAttemptEpochMillis = new AtomicLong();
    private final AtomicLong lastSuccessEpochMillis = new AtomicLong();
    private final AtomicBoolean lastSucceeded = new AtomicBoolean();
    private final AtomicBoolean degraded = new AtomicBoolean();
    @Nullable
    private volatile String lastError;

    public RemoteWhitelistManager(ConfigAccess config, RemoteWhitelistStore store, UuidLookup resolver) {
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
        this.store.loadFromCache();
        if (this.config.enabled()) {
            this.scheduleFetch(0);
            int interval = this.config.pollIntervalSeconds();
            if (interval > 0) {
                this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread thread = new Thread(r, "RemoteWhitelist-Refresh");
                    thread.setDaemon(true);
                    return thread;
                });
                this.scheduler.scheduleWithFixedDelay(this::fetchSafe, interval, interval, TimeUnit.SECONDS);
                RemoteWhitelistManager.LOGGER.info(
                    "Remote whitelist scheduled to refresh every {} seconds", interval);
            }
        }
    }

    /** 停止周期刷新。可安全地多次调用。 */
    public void stop() {
        if (!this.running.compareAndSet(true, false)) {
            return;
        }
        if (this.scheduler != null) {
            this.scheduler.shutdownNow();
            this.scheduler = null;
        }
    }

    /** 在后台线程上触发一次刷新，不阻塞调用方线程；供 reload 命令使用。 */
    public void refreshNow() {
        Thread thread = new Thread(() -> RemoteWhitelistManager.this.fetchSafe(),
            "RemoteWhitelist-Reload");
        thread.setDaemon(true);
        thread.start();
    }

    private void scheduleFetch(long delaySeconds) {
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(delaySeconds * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            RemoteWhitelistManager.this.fetchSafe();
        }, "RemoteWhitelist-Fetch");
        thread.setDaemon(true);
        thread.start();
    }

    private void fetchSafe() {
        if (!this.config.enabled() || this.config.url().trim().isEmpty()) {
            return;
        }
        try {
            this.fetch();
        } catch (RuntimeException e) {
            this.lastError = e.toString();
            RemoteWhitelistManager.LOGGER.error("Unexpected error while fetching remote whitelist", e);
        }
    }

    private void fetch() {
        this.lastAttemptEpochMillis.set(System.currentTimeMillis());
        final String body;
        try {
            body = RemoteWhitelistManager.download(this.config.url());
        } catch (IOException e) {
            this.lastSucceeded.set(false);
            String message = "Failed to fetch whitelist data from " + this.config.url() + ": " + e;
            this.lastError = message;
            RemoteWhitelistManager.LOGGER.warn(message);
            this.degradeOrClear();
            return;
        }
        final List<PlayerIdentity> parsed;
        try {
            parsed = this.parseBody(body);
        } catch (JsonParseException | FormatException e) {
            this.lastSucceeded.set(false);
            String message = "Failed to parse whitelist data from " + this.config.url() + ": " + e.getMessage();
            this.lastError = message;
            RemoteWhitelistManager.LOGGER.warn(message);
            this.degradeOrClear();
            return;
        }
        this.degraded.set(false);
        this.store.replaceAll(parsed, true);
        this.lastSuccessEpochMillis.set(System.currentTimeMillis());
        this.lastSucceeded.set(true);
        RemoteWhitelistManager.LOGGER.info("Remote whitelist updated: {} entries", parsed.size());
    }

    /** 从磁盘加载上一次成功的结果；没有则清空白名单。 */
    private void degradeOrClear() {
        boolean hadCache = this.store.loadFromCache();
        if (!hadCache) {
            this.degraded.set(false);
            this.store.replaceAll(Collections.emptyList(), true);
            RemoteWhitelistManager.LOGGER.warn("No cached remote whitelist available; whitelist emptied");
        } else {
            this.degraded.set(true);
            RemoteWhitelistManager.LOGGER.warn(
                "Degraded to the last cached remote whitelist ({} entries)", this.store.size());
        }
    }

    private static String download(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(RemoteWhitelistManager.CONNECT_TIMEOUT_MILLIS);
            connection.setReadTimeout(RemoteWhitelistManager.READ_TIMEOUT_MILLIS);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Accept", "application/json");
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + status);
            }
            try (InputStream stream = connection.getInputStream()) {
                return RemoteWhitelistManager.readAll(stream);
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
            // 条目必须已带 uuid；丢弃缺失 uuid 的条目。
            List<PlayerIdentity> out = new ArrayList<>();
            for (WhitelistFormat.Entry entry : rawEntries) {
                if (entry.uuid() == null) {
                    RemoteWhitelistManager.LOGGER.warn(
                        "Dropping {} from remote whitelist: format requires <uuid> but the data did not provide one",
                        entry.name());
                    continue;
                }
                out.add(new PlayerIdentity(entry.name(), entry.uuid()));
            }
            return out;
        }
        // 格式中无 <uuid>：逐个名字解析 uuid，丢弃无法解析的。
        List<String> names = new ArrayList<>();
        for (WhitelistFormat.Entry entry : rawEntries) {
            names.add(entry.name());
        }
        Map<String, UUID> resolved = this.resolver.resolve(names);
        List<PlayerIdentity> out = new ArrayList<>();
        for (String name : names) {
            UUID uuid = resolved.get(name);
            if (uuid == null) {
                RemoteWhitelistManager.LOGGER.warn(
                    "Dropping {} from remote whitelist: no uuid could be resolved", name);
                continue;
            }
            out.add(new PlayerIdentity(name, uuid));
        }
        return out;
    }

    /** 供 {@code status} 子命令使用的当前状态快照。 */
    public Status status() {
        return new Status(
            this.store.size(),
            this.degraded.get(),
            this.lastAttemptEpochMillis.get(),
            this.lastSuccessEpochMillis.get(),
            this.lastSucceeded.get(),
            this.lastError == null ? "" : this.lastError
        );
    }

    public static final class Status {
        public final int size;
        public final boolean degraded;
        public final long lastAttemptEpochMillis;
        public final long lastSuccessEpochMillis;
        public final boolean lastSucceeded;
        public final String lastError;

        Status(int size, boolean degraded, long lastAttempt, long lastSuccess,
            boolean lastSucceeded, String lastError) {
            this.size = size;
            this.degraded = degraded;
            this.lastAttemptEpochMillis = lastAttempt;
            this.lastSuccessEpochMillis = lastSuccess;
            this.lastSucceeded = lastSucceeded;
            this.lastError = lastError;
        }
    }
}
