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

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.qiushui1012.mod.remotewhitelist.util.Uuids;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

/** 保存按 UUID 和登录名查询的远程白名单，刷新失败时可从磁盘恢复最近一次成功的结果。 */
public final class RemoteWhitelistStore {

    private static final Logger LOGGER = LogManager.getLogger(RemoteWhitelistStore.class);

    @Nullable
    private final Path cacheFile;

    private volatile Map<UUID, PlayerIdentity> byUuid = Collections.emptyMap();
    // 缓存中缺少 UUID 的条目只能通过登录名查询。
    private volatile Map<String, PlayerIdentity> byName = Collections.emptyMap();

    /** 创建远程白名单存储，并设置可选的缓存文件。 */
    public RemoteWhitelistStore(@Nullable Path cacheFile) {
        this.cacheFile = cacheFile;
    }

    /** 给定的 UUID 是否在远程白名单上。 */
    public boolean contains(UUID uuid) {
        return this.byUuid.containsKey(uuid);
    }

    /** 按登录名查找玩家，忽略大小写。 */
    public boolean containsPlayerName(String name) {
        String lower = name.toLowerCase(java.util.Locale.ROOT);
        if (this.byName.containsKey(lower)) {
            return true;
        }
        for (PlayerIdentity entry : this.byUuid.values()) {
            if (entry.name().toLowerCase(java.util.Locale.ROOT).equals(lower)) {
                return true;
            }
        }
        return false;
    }

    /** 远程白名单的大小（含已解析 UUID 的条目与尚未解析的名字）。 */
    public int size() {
        return this.byUuid.size() + this.byName.size();
    }

    /**
     * 用给定条目整体替换白名单。可选的 {@code cacheNow} 标志把新状态写入磁盘；
     * 从缓存文件加载已有状态时传 {@code false}。
     */
    synchronized void replaceAll(Collection<PlayerIdentity> entries, boolean cacheNow) {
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
        if (cacheNow) {
            this.writeCache(uuidMap, nameMap);
        }
    }

    /**
     * 加载磁盘缓存（若存在）。磁盘上有先前成功拉取的结果时返回 {@code true}，否则
     * 返回 {@code false}；文件访问或 JSON 内容异常时记录日志并返回 {@code false}。
     */
    synchronized boolean loadFromCache() {
        Path file = this.cacheFile;
        if (file == null) {
            return false;
        }
        try {
            if (!Files.isRegularFile(file)) {
                return false;
            }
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
            RemoteWhitelistStore.LOGGER.info(
                "Remote whitelist loaded {} entries from cache {}", parsed.size(), file);
            return true;
        } catch (IOException | JsonParseException | IllegalStateException | SecurityException e) {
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
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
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
        } catch (IOException | SecurityException e) {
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
