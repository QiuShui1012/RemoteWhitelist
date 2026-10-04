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
import com.qiushui1012.mod.remotewhitelist.util.Uuids;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 远程白名单的内存持有者，外加其磁盘缓存。
 *
 * <p>磁盘缓存保存最近一次成功拉取到的白名单，这样之后某次拉取失败时可以降级到它
 * 而不是清空白名单。该存储内部做了同步，读取方总能观察到一致的快照。</p>
 */
public final class RemoteWhitelistStore {

    private static final Logger LOGGER = LogManager.getLogger(RemoteWhitelistStore.class);

    @Nullable
    private final Path cacheFile;

    /** uuid -> 当前远程白名单上的玩家身份。 */
    private volatile Map<UUID, PlayerIdentity> byUuid = Collections.emptyMap();
    /** 小写名字 -> uuid 仍未知的玩家身份。 */
    private volatile Map<String, PlayerIdentity> byName = Collections.emptyMap();
    private volatile long lastSuccessEpochMillis;
    private volatile boolean loadedFromCache;

    public RemoteWhitelistStore(@Nullable Path cacheFile) {
        this.cacheFile = cacheFile;
    }

    /** 当前远程白名单的快照。白名单未设置时为空。 */
    public Collection<PlayerIdentity> snapshot() {
        return Collections.unmodifiableCollection(this.byUuid.values());
    }

    /** 给定的 uuid 是否在远程白名单上。 */
    public boolean contains(UUID uuid) {
        return this.byUuid.containsKey(uuid);
    }

    /** 给定的小写名字是否在远程白名单上。 */
    public boolean containsName(String name) {
        return this.byName.containsKey(name.toLowerCase(java.util.Locale.ROOT));
    }

    /** 给定的玩家名（任意大小写）是否在远程白名单上。 */
    public boolean containsPlayerName(String name) {
        if (this.containsName(name)) {
            return true;
        }
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        for (PlayerIdentity entry : this.byUuid.values()) {
            if (entry.name().toLowerCase(java.util.Locale.ROOT).equals(lower)) {
                return true;
            }
        }
        return false;
    }

    /** 远程白名单的大小（含已解析 uuid 的条目与尚未解析的名字）。 */
    public int size() {
        return this.byUuid.size() + this.byName.size();
    }

    public long lastSuccessEpochMillis() {
        return this.lastSuccessEpochMillis;
    }

    public boolean loadedFromCache() {
        return this.loadedFromCache;
    }

    /**
     * 用给定条目整体替换白名单。可选的 {@code cacheNow} 标志把新状态持久化到磁盘；
     * 当安装的是降级缓存读取（文件里已经是该状态）时传 {@code false}。
     */
    public synchronized void replaceAll(Collection<PlayerIdentity> entries, boolean cacheNow) {
        Map<UUID, PlayerIdentity> uuidMap = new LinkedHashMap<>();
        Map<String, PlayerIdentity> nameMap = new LinkedHashMap<>();
        for (PlayerIdentity entry : entries) {
            UUID uuid = entry.uuid();
            if (uuid != null) {
                uuidMap.put(uuid, entry);
            } else {
                nameMap.put(entry.name().toLowerCase(java.util.Locale.ROOT), entry);
            }
        }
        this.byUuid = Collections.unmodifiableMap(uuidMap);
        this.byName = Collections.unmodifiableMap(nameMap);
        this.lastSuccessEpochMillis = System.currentTimeMillis();
        if (cacheNow) {
            this.writeCache(uuidMap, nameMap);
        }
    }

    /**
     * 加载磁盘缓存（若存在）。磁盘上有先前成功拉取的结果时返回 {@code true}，否则
     * 返回 {@code false}。该方法从不抛异常。
     */
    public synchronized boolean loadFromCache() {
        Path file = this.cacheFile;
        if (file == null || !Files.isRegularFile(file)) {
            return false;
        }
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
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
            this.replaceAll(parsed, false);
            this.loadedFromCache = true;
            RemoteWhitelistStore.LOGGER.info(
                "Remote whitelist loaded {} entries from cache {}", parsed.size(), file);
            return true;
        } catch (IOException | JsonParseException | IllegalStateException e) {
            RemoteWhitelistStore.LOGGER.warn(
                "Failed to read remote whitelist cache {}: {}", file, e.toString());
            return false;
        }
    }

    private void writeCache(Map<UUID, PlayerIdentity> uuidMap, Map<String, PlayerIdentity> nameMap) {
        Path file = this.cacheFile;
        if (file == null) {
            return;
        }
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            JsonObject root = new JsonObject();
            root.addProperty("lastSuccess", System.currentTimeMillis());
            JsonArray players = new JsonArray();
            for (PlayerIdentity entry : uuidMap.values()) {
                players.add(RemoteWhitelistStore.toJson(entry));
            }
            for (PlayerIdentity entry : nameMap.values()) {
                players.add(RemoteWhitelistStore.toJson(entry));
            }
            root.add("players", players);
            Files.write(file, root.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            RemoteWhitelistStore.LOGGER.warn(
                "Failed to write remote whitelist cache {}: {}", file, e.toString());
        }
    }

    private static JsonObject toJson(PlayerIdentity entry) {
        JsonObject json = new JsonObject();
        json.addProperty("name", entry.name());
        UUID uuid = entry.uuid();
        if (uuid != null) {
            json.addProperty("uuid", uuid.toString());
        }
        return json;
    }
}
