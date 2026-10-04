package com.qiushui1012.mod.remotewhitelist;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.qiushui1012.mod.remotewhitelist.util.Jsons;
import net.fabricmc.loader.api.FabricLoader;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 远程白名单的 Fabric 配置（1.14.4–26.3）。
 *
 * <p>Fabric 没有 Forge/NeoForge 那样的 config spec，因此这里直接读写
 * {@code config/remotewhitelist.json}；字段名与另外两个平台保持一致。缺失的字段
 * 回退到默认值，文件不存在时写入一份默认配置。</p>
 */
public final class Config {

    public static final String DEFAULT_FORMAT = "[{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]";

    private static final Logger LOGGER = LogManager.getLogger(Config.class);
    private static final boolean DEFAULT_ENABLED = true;
    private static final String DEFAULT_URL = "";
    private static final int DEFAULT_POLL_INTERVAL_SECONDS = 0;
    private static final int DEFAULT_LOOKUP_RETRIES = 5;
    private static final String DEFAULT_WS_URL = "";
    private static final String DEFAULT_WS_API_KEY = "";
    private static final boolean DEFAULT_WS_RECONNECT = true;

    private static volatile RemoteWhitelistConfig current = Config.defaults();

    private Config() {
    }

    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("remotewhitelist.json");
    }

    /** 相对配置目录的缓存文件，保存最近一次成功的白名单。 */
    public static Path cacheFile() {
        return FabricLoader.getInstance().getConfigDir().resolve("remotewhitelist-cache.json");
    }

    /** 读取配置；文件不存在时写入一份默认值，读取失败时保留先前的值。 */
    public static synchronized void load() {
        Path path = Config.file();
        if (!Files.isRegularFile(path)) {
            Config.current = Config.defaults();
            Config.writeDefaults(path);
            return;
        }
        try {
            JsonObject root = Jsons
                .parse(new String(Files.readAllBytes(path), StandardCharsets.UTF_8))
                .getAsJsonObject();
            Config.current = new RemoteWhitelistConfig(
                Config.bool(root, "enabled", Config.DEFAULT_ENABLED),
                Config.string(root, "url", Config.DEFAULT_URL),
                Config.string(root, "format", Config.DEFAULT_FORMAT),
                Config.integer(root, "pollIntervalSeconds", Config.DEFAULT_POLL_INTERVAL_SECONDS),
                Config.integer(root, "lookupRetries", Config.DEFAULT_LOOKUP_RETRIES),
                Config.string(root, "wsUrl", Config.DEFAULT_WS_URL),
                Config.string(root, "wsApiKey", Config.DEFAULT_WS_API_KEY),
                Config.stringList(root, "wsEventTypes"),
                Config.bool(root, "wsReconnect", Config.DEFAULT_WS_RECONNECT));
        } catch (IOException | JsonParseException | IllegalStateException e) {
            Config.LOGGER.warn("Failed to read {}: {}", path, e.toString());
        }
    }

    /** 重新读取配置并返回一份快照。 */
    public static RemoteWhitelistConfig snapshot() {
        Config.load();
        return Config.current;
    }

    private static RemoteWhitelistConfig defaults() {
        return new RemoteWhitelistConfig(
            Config.DEFAULT_ENABLED,
            Config.DEFAULT_URL,
            Config.DEFAULT_FORMAT,
            Config.DEFAULT_POLL_INTERVAL_SECONDS,
            Config.DEFAULT_LOOKUP_RETRIES,
            Config.DEFAULT_WS_URL,
            Config.DEFAULT_WS_API_KEY,
            Collections.emptyList(),
            Config.DEFAULT_WS_RECONNECT);
    }

    private static void writeDefaults(Path path) {
        JsonObject root = new JsonObject();
        root.addProperty("enabled", Config.DEFAULT_ENABLED);
        root.addProperty("url", Config.DEFAULT_URL);
        root.addProperty("format", Config.DEFAULT_FORMAT);
        root.addProperty("pollIntervalSeconds", Config.DEFAULT_POLL_INTERVAL_SECONDS);
        root.addProperty("lookupRetries", Config.DEFAULT_LOOKUP_RETRIES);
        root.addProperty("wsUrl", Config.DEFAULT_WS_URL);
        root.addProperty("wsApiKey", Config.DEFAULT_WS_API_KEY);
        root.add("wsEventTypes", new JsonArray());
        root.addProperty("wsReconnect", Config.DEFAULT_WS_RECONNECT);
        try {
            Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(path, root.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            Config.LOGGER.warn("Failed to write {}: {}", path, e.toString());
        }
    }

    private static boolean bool(JsonObject root, String key, boolean fallback) {
        JsonElement value = root.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            return fallback;
        }
        return value.getAsBoolean();
    }

    private static int integer(JsonObject root, String key, int fallback) {
        JsonElement value = root.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            return fallback;
        }
        return value.getAsInt();
    }

    private static String string(JsonObject root, String key, String fallback) {
        JsonElement value = root.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            return fallback;
        }
        return value.getAsString();
    }

    private static List<String> stringList(JsonObject root, String key) {
        JsonElement value = root.get(key);
        if (value == null || !value.isJsonArray()) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        for (JsonElement element : value.getAsJsonArray()) {
            if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()) {
                out.add(element.getAsString());
            }
        }
        return out;
    }
}
