package com.qiushui1012.mod.remotewhitelist;

import java.nio.file.Path;
import java.util.List;

import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;

/** 远程白名单的服务端配置。 */
public final class Config {

    public static final String DEFAULT_FORMAT = "[{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]";

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLED = Config.BUILDER
        .comment(
            "远程白名单是否启用。为 false 时本模组什么都不做，",
            "原版白名单行为不被改动。")
        .define("enabled", true);

    public static final ModConfigSpec.ConfigValue<String> URL = Config.BUILDER
        .comment(
            "提供白名单 JSON 数据的 URL。留空则禁用远程白名单。",
            "示例：https://example.com/whitelist.json")
        .define("url", "");

    public static final ModConfigSpec.ConfigValue<String> FORMAT = Config.BUILDER
        .comment(
            "描述如何读取 url 所提供数据的格式模板。",
            "模板是一个含占位符的 JSON 文档。模板中的数组按元素逐个套用；",
            "<name> 与 <uuid> 标明玩家名字 / uuid 的出处。",
            "默认（原版风格列表）：[{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]",
            "仅名字：{\"minecraft_ids\":[\"<name>\"]}",
            "当格式中不含 <uuid> 时，模组会通过服务端的资料库服务解析每个 <name>。")
        .define("format", Config.DEFAULT_FORMAT);

    public static final ModConfigSpec.IntValue POLL_INTERVAL_SECONDS = Config.BUILDER
        .comment(
            "每隔这么多秒刷新一次远程白名单。0 表示不做周期刷新",
            "（在服务端启动时及通过 reload 命令拉取）。")
        .defineInRange("pollIntervalSeconds", 0, 0, 86_400);

    public static final ModConfigSpec.IntValue LOOKUP_RETRIES = Config.BUILDER
        .comment(
            "某个名字无法从资料库解析出 uuid 时，额外重试的次数。",
            "0 表示不重试。")
        .defineInRange("lookupRetries", 5, 0, 100);

    public static final ModConfigSpec.ConfigValue<String> WS_URL = Config.BUILDER
        .comment(
            "WebSocket 服务端地址（ws:// 或 wss://）。留空则禁用 WebSocket。",
            "连接建立后，收到匹配事件时模组会重新拉取一次白名单。")
        .define("wsUrl", "");

    public static final ModConfigSpec.ConfigValue<String> WS_API_KEY = Config.BUILDER
        .comment(
            "可选的 API Key。设置后连接时同时以 Authorization: Bearer <key> 与 X-API-Key: <key> 头发送。")
        .define("wsApiKey", "");

    public static final ModConfigSpec.ConfigValue<List<? extends String>> WS_EVENT_TYPES = Config.BUILDER
        .comment(
            "需要触发重新拉取的事件类型列表。每条消息若为 JSON，当 type 为 \"event\" 且含 event 字段时",
            "取 event 字段作为事件类型，否则优先取 type（没有 type 时取 event）；忽略 pong/error 控制帧；",
            "纯文本则整条作为事件类型。列表为空时，收到任意非控制消息都触发重新拉取。")
        .defineList("wsEventTypes", List.of(), element -> element instanceof String);

    public static final ModConfigSpec.BooleanValue WS_SUBSCRIBE = Config.BUILDER
        .comment(
            "连接建立后是否发送订阅帧：{\"type\":\"subscribe\",\"events\":[...]}",
            "（wsEventTypes 为空时省略 events 字段以订阅全部允许事件）。",
            "对接不需要订阅握手的简单推送服务端时可设为 false。")
        .define("wsSubscribe", true);

    public static final ModConfigSpec.BooleanValue WS_RECONNECT = Config.BUILDER
        .comment(
            "断线后是否自动重连。重连等待按指数退避：第 1 次约 0.5–1s，每次翻倍，",
            "第 6 次起封顶在 30s–60s 之间随机。为 false 时断线后不重连。")
        .define("wsReconnect", true);

    private static final ModConfigSpec SPEC = Config.BUILDER.build();

    private Config() {
    }

    public static ModConfigSpec spec() {
        return Config.SPEC;
    }

    /** 相对配置目录的缓存文件，保存最近一次成功的白名单。 */
    public static Path cacheFile() {
        return FMLPaths.CONFIGDIR.get().resolve("remotewhitelist-cache.json");
    }

    /** 复制出来给 manager 使用的实时值。 */
    public static RemoteWhitelistConfig snapshot() {
        return new RemoteWhitelistConfig(
            Config.ENABLED.get(),
            Config.URL.get(),
            Config.FORMAT.get(),
            Config.POLL_INTERVAL_SECONDS.get(),
            Config.LOOKUP_RETRIES.get(),
            Config.WS_URL.get(),
            Config.WS_API_KEY.get(),
            List.copyOf(Config.WS_EVENT_TYPES.get()),
            Config.WS_SUBSCRIBE.get(),
            Config.WS_RECONNECT.get());
    }

    /** 与白名单 manager 相关的配置值的不可变快照。 */
    public record RemoteWhitelistConfig(
        boolean enabled,
        String url,
        String format,
        int pollIntervalSeconds,
        int lookupRetries,
        String wsUrl,
        String wsApiKey,
        List<String> wsEventTypes,
        boolean wsSubscribe,
        boolean wsReconnect
    ) {
    }
}
