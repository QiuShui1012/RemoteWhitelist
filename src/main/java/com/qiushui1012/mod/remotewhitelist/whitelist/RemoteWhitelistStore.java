package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.qiushui1012.mod.remotewhitelist.util.Uuids;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * In-memory holder of the remote whitelist plus its on-disk cache.
 *
 * <p>The disk cache keeps the last successfully fetched whitelist so that a later
 * fetch failure can degrade to it instead of emptying the whitelist. The store is
 * internally synchronized so readers always observe a consistent snapshot.
 */
public final class RemoteWhitelistStore {

    private static final Logger LOGGER = LoggerFactory.getLogger(RemoteWhitelistStore.class);

    private final Path cacheFile;

    /** Uuid -> identity for players currently on the remote whitelist. */
    private volatile Map<UUID, PlayerIdentity> byUuid = Map.of();
    /** Lower-case name -> identity for players whose uuid is still unknown. */
    private volatile Map<String, PlayerIdentity> byName = Map.of();
    private volatile long lastSuccessEpochMillis;
    private volatile boolean loadedFromCache;

    public RemoteWhitelistStore(Path cacheFile) {
        this.cacheFile = cacheFile;
    }

    /** Snapshot of the current remote whitelist. Empty when the whitelist is not set. */
    public Collection<PlayerIdentity> snapshot() {
        return Collections.unmodifiableCollection(byUuid.values());
    }

    /** Whether the given uuid is on the remote whitelist. */
    public boolean contains(UUID uuid) {
        return byUuid.containsKey(uuid);
    }

    /** Whether the given lower-case name is on the remote whitelist. */
    public boolean containsName(String name) {
        return byName.containsKey(name.toLowerCase(java.util.Locale.ROOT));
    }

    /** Whether the given player name (any case) is on the remote whitelist. */
    public boolean containsPlayerName(String name) {
        if (containsName(name)) {
            return true;
        }
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        for (PlayerIdentity entry : byUuid.values()) {
            if (entry.name().toLowerCase(java.util.Locale.ROOT).equals(lower)) {
                return true;
            }
        }
        return false;
    }

    /** Size of the remote whitelist (uuid-resolved entries plus unresolved names). */
    public int size() {
        return byUuid.size() + byName.size();
    }

    public long lastSuccessEpochMillis() {
        return lastSuccessEpochMillis;
    }

    public boolean loadedFromCache() {
        return loadedFromCache;
    }

    /**
     * Replaces the whole whitelist with the given entries. The optional {@code cacheNow}
     * flag persists the new state to disk; pass {@code false} when installing a degraded
     * cache read (the file already holds that state).
     */
    public synchronized void replaceAll(Collection<PlayerIdentity> entries, boolean cacheNow) {
        Map<UUID, PlayerIdentity> uuidMap = new LinkedHashMap<>();
        Map<String, PlayerIdentity> nameMap = new LinkedHashMap<>();
        for (PlayerIdentity entry : entries) {
            if (entry.uuid() != null) {
                uuidMap.put(entry.uuid(), entry);
            } else {
                nameMap.put(entry.name().toLowerCase(java.util.Locale.ROOT), entry);
            }
        }
        byUuid = Collections.unmodifiableMap(uuidMap);
        byName = Collections.unmodifiableMap(nameMap);
        lastSuccessEpochMillis = System.currentTimeMillis();
        if (cacheNow) {
            writeCache(uuidMap, nameMap);
        }
    }

    /**
     * Loads the disk cache if present. Returns {@code true} when a previous successful
     * fetch existed on disk, {@code false} otherwise. Never throws.
     */
    public synchronized boolean loadFromCache() {
        if (cacheFile == null || !Files.isRegularFile(cacheFile)) {
            return false;
        }
        try {
            String text = Files.readString(cacheFile, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            JsonElement players = root.get("players");
            if (players == null || !players.isJsonArray()) {
                return false;
            }
            List<PlayerIdentity> parsed = new ArrayList<>();
            for (JsonElement element : players.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject entry = element.getAsJsonObject();
                JsonElement name = entry.get("name");
                if (name == null || !name.isJsonPrimitive()) {
                    continue;
                }
                JsonElement uuid = entry.get("uuid");
                UUID parsedUuid = uuid != null && uuid.isJsonPrimitive() ? Uuids.tryParse(uuid.getAsString()) : null;
                parsed.add(new PlayerIdentity(name.getAsString(), parsedUuid));
            }
            replaceAll(parsed, false);
            loadedFromCache = true;
            LOGGER.info("Remote whitelist loaded {} entries from cache {}", parsed.size(), cacheFile);
            return true;
        } catch (IOException | JsonParseException | IllegalStateException e) {
            LOGGER.warn("Failed to read remote whitelist cache {}: {}", cacheFile, e.toString());
            return false;
        }
    }

    private void writeCache(Map<UUID, PlayerIdentity> uuidMap, Map<String, PlayerIdentity> nameMap) {
        if (cacheFile == null) {
            return;
        }
        try {
            if (cacheFile.getParent() != null) {
                Files.createDirectories(cacheFile.getParent());
            }
            JsonObject root = new JsonObject();
            root.addProperty("lastSuccess", System.currentTimeMillis());
            JsonArray players = new JsonArray();
            for (PlayerIdentity entry : uuidMap.values()) {
                players.add(toJson(entry));
            }
            for (PlayerIdentity entry : nameMap.values()) {
                players.add(toJson(entry));
            }
            root.add("players", players);
            Files.writeString(cacheFile, root.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to write remote whitelist cache {}: {}", cacheFile, e.toString());
        }
    }

    private static JsonObject toJson(PlayerIdentity entry) {
        JsonObject json = new JsonObject();
        json.addProperty("name", entry.name());
        if (entry.uuid() != null) {
            json.addProperty("uuid", entry.uuid().toString());
        }
        return json;
    }
}
