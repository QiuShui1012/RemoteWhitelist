package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Fetches the whitelist data from the configured url, parses it with the configured
 * format and keeps the {@link RemoteWhitelistStore} up to date.
 *
 * <p>Behaviour on failure: when a fetch or parse fails and a previously successful
 * result exists on disk it is loaded as a fallback (a warning is logged); when no
 * cached data exists the remote whitelist is emptied. A failed refresh never throws.
 */
public final class RemoteWhitelistManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(RemoteWhitelistManager.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    /** Injected configuration accessors so this class stays free of MC classes. */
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
    private final MojangUuidResolver resolver;
    private final HttpClient http;
    private final AtomicBoolean running = new AtomicBoolean();
    @Nullable
    private ScheduledExecutorService scheduler;
    private final AtomicLong lastAttemptEpochMillis = new AtomicLong();
    private final AtomicLong lastSuccessEpochMillis = new AtomicLong();
    private final AtomicBoolean lastSucceeded = new AtomicBoolean();
    private final AtomicBoolean degraded = new AtomicBoolean();
    @Nullable
    private volatile String lastError;

    public RemoteWhitelistManager(ConfigAccess config, RemoteWhitelistStore store, MojangUuidResolver resolver) {
        this.config = config;
        this.store = store;
        this.resolver = resolver;
        this.http = HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();
    }

    public RemoteWhitelistStore store() {
        return store;
    }

    /** Loads the disk cache and starts the initial fetch on a worker thread. */
    public void start() {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        store.loadFromCache();
        if (config.enabled()) {
            scheduleFetch(0);
            int interval = config.pollIntervalSeconds();
            if (interval > 0) {
                scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                    Thread thread = new Thread(r, "RemoteWhitelist-Refresh");
                    thread.setDaemon(true);
                    return thread;
                });
                scheduler.scheduleWithFixedDelay(this::fetchSafe, interval, interval, TimeUnit.SECONDS);
                LOGGER.info("Remote whitelist scheduled to refresh every {} seconds", interval);
            }
        }
    }

    /** Stops periodic refreshes. Safe to call multiple times. */
    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    /** Triggers an immediate refresh on the caller's thread; used by the reload command. */
    public void refreshNow() {
        fetchSafe();
    }

    private void scheduleFetch(long delaySeconds) {
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(delaySeconds * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            fetchSafe();
        }, "RemoteWhitelist-Fetch");
        thread.setDaemon(true);
        thread.start();
    }

    private void fetchSafe() {
        if (!config.enabled() || config.url() == null || config.url().isBlank()) {
            return;
        }
        try {
            fetch();
        } catch (RuntimeException e) {
            lastError = e.toString();
            LOGGER.error("Unexpected error while fetching remote whitelist", e);
        }
    }

    private void fetch() {
        lastAttemptEpochMillis.set(System.currentTimeMillis());
        String body;
        try {
            body = download(config.url());
        } catch (IOException | InterruptedException e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            lastSucceeded.set(false);
            String message = "Failed to fetch whitelist data from " + config.url() + ": " + e;
            lastError = message;
            LOGGER.warn(message);
            degradeOrClear();
            return;
        }
        final List<PlayerIdentity> parsed;
        try {
            parsed = parseBody(body);
        } catch (JsonParseException | FormatException e) {
            lastSucceeded.set(false);
            String message = "Failed to parse whitelist data from " + config.url() + ": " + e.getMessage();
            lastError = message;
            LOGGER.warn(message);
            degradeOrClear();
            return;
        }
        degraded.set(false);
        store.replaceAll(parsed, true);
        lastSuccessEpochMillis.set(System.currentTimeMillis());
        lastSucceeded.set(true);
        LOGGER.info("Remote whitelist updated: {} entries", parsed.size());
    }

    /** Loads the previous successful result from disk, or clears the whitelist. */
    private void degradeOrClear() {
        boolean hadCache = store.loadFromCache();
        if (!hadCache) {
            degraded.set(false);
            store.replaceAll(List.of(), true);
            LOGGER.warn("No cached remote whitelist available; whitelist emptied");
        } else {
            degraded.set(true);
            LOGGER.warn("Degraded to the last cached remote whitelist ({} entries)", store.size());
        }
    }

    private String download(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
            .timeout(REQUEST_TIMEOUT)
            .header("Accept", "application/json")
            .GET()
            .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return response.body();
    }

    private List<PlayerIdentity> parseBody(String body) throws JsonParseException, FormatException {
        JsonElement data;
        try {
            data = JsonParser.parseString(body);
        } catch (JsonParseException e) {
            throw e;
        }
        WhitelistFormat format = WhitelistFormat.compile(config.format());
        List<WhitelistFormat.Entry> rawEntries = format.collectRaw(data);
        if (format.hasUuidPlaceholder()) {
            // Entries must already carry a uuid; drop those without one.
            List<PlayerIdentity> out = new ArrayList<>();
            for (WhitelistFormat.Entry entry : rawEntries) {
                if (entry.uuid() == null) {
                    LOGGER.warn(
                        "Dropping {} from remote whitelist: format requires <uuid> but the data did not provide one",
                        entry.name());
                    continue;
                }
                out.add(new PlayerIdentity(entry.name(), entry.uuid()));
            }
            return out;
        }
        // No <uuid> in the format: resolve each name against Mojang; drop unresolved ones.
        List<String> names = new ArrayList<>();
        for (WhitelistFormat.Entry entry : rawEntries) {
            names.add(entry.name());
        }
        Map<String, UUID> resolved = resolver.resolve(names);
        List<PlayerIdentity> out = new ArrayList<>();
        for (String name : names) {
            UUID uuid = resolved.get(name);
            if (uuid == null) {
                resolver.markAbsent(name);
                LOGGER.warn("Dropping {} from remote whitelist: no uuid could be resolved from Mojang", name);
                continue;
            }
            out.add(new PlayerIdentity(name, uuid));
        }
        return out;
    }

    /** Current status snapshot for the {@code status} sub-command. */
    public Status status() {
        return new Status(
            store.size(),
            degraded.get(),
            lastAttemptEpochMillis.get(),
            lastSuccessEpochMillis.get(),
            lastSucceeded.get(),
            lastError == null ? "" : lastError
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
