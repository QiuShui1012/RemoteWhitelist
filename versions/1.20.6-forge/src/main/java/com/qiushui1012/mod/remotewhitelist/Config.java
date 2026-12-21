package com.qiushui1012.mod.remotewhitelist;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

import com.qiushui1012.mod.remotewhitelist.whitelist.WsReloader;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.loading.FMLPaths;

/** Forge 服务端配置。 */
final class Config {

    private static final String DEFAULT_FORMAT = "[{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]";

    private static final ForgeConfigSpec.Builder BUILDER = new ForgeConfigSpec.Builder();

    private static final ForgeConfigSpec.BooleanValue ENABLED = Config.BUILDER
        .comment(
            "关闭后仅使用原版白名单，忽略远程缓存和刷新事件。")
        .define("enabled", true);

    private static final ForgeConfigSpec.ConfigValue<String> URL = Config.BUILDER
        .comment(
            "提供白名单 JSON 数据的 URL。留空则禁用远程白名单。",
            "示例：https://example.com/whitelist.json")
        .define("url", "");

    private static final ForgeConfigSpec.ConfigValue<String> FORMAT = Config.BUILDER
        .comment(
            "从远程 JSON 中提取玩家信息的格式模板。",
            "模板是一个含占位符的 JSON 文档。模板中的数组按元素逐个套用；",
            "<name> 与 <uuid> 分别标明玩家名和 UUID 的位置。",
            "默认（原版风格列表）：[{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]",
            "仅名字：{\"minecraft_ids\":[\"<name>\"]}",
            "模板省略 <uuid> 时，服务器通过玩家名查询 UUID。")
        .define("format", Config.DEFAULT_FORMAT);

    private static final ForgeConfigSpec.IntValue POLL_INTERVAL_SECONDS = Config.BUILDER
        .comment(
            "定时刷新间隔，单位为秒。设为 0 时仅在启动、执行 reload 或收到订阅事件时刷新。")
        .defineInRange("pollIntervalSeconds", 0, 0, 86_400);

    private static final ForgeConfigSpec.IntValue LOOKUP_RETRIES = Config.BUILDER
        .comment(
            "查询玩家 UUID 失败后的重试次数，设为 0 可关闭重试。")
        .defineInRange("lookupRetries", 5, 0, 100);

    private static final ForgeConfigSpec.ConfigValue<String> WS_URL = Config.BUILDER
        .comment(
            "WebSocket 服务端地址（ws:// 或 wss://）。留空则禁用 WebSocket。",
            "连接建立后，收到匹配事件时模组会重新拉取一次白名单。")
        .define("wsUrl", "");

    private static final ForgeConfigSpec.ConfigValue<String> WS_API_KEY = Config.BUILDER
        .comment(
            "设置后使用 Authorization: Bearer <key> 和 X-API-Key: <key> 两个请求头。")
        .define("wsApiKey", "");

    private static final ForgeConfigSpec.ConfigValue<List<? extends String>> WS_EVENT_TYPES = Config.BUILDER
        .comment(
            "只在收到指定类型的事件时刷新。列表为空时接收所有业务事件。",
            "JSON 消息取 type；type 为 event 或缺失时取 event 字段。纯文本使用整条消息。",
            "忽略 subscribed、pong 和 error 控制消息。")
        .defineList("wsEventTypes", Collections.<String>emptyList(), element -> element instanceof String);

    private static final ForgeConfigSpec.BooleanValue WS_SUBSCRIBE = Config.BUILDER
        .comment("连接成功后发送 subscribe 消息。服务端直接推送事件时可关闭。")
        .define("wsSubscribe", true);

    private static final ForgeConfigSpec.BooleanValue WS_RECONNECT = Config.BUILDER
        .comment(
            "启用自动重连后，首次等待 0.5 至 1 秒，随后逐次翻倍。",
            "从第 6 次起，每次随机等待 30 至 60 秒。")
        .define("wsReconnect", true);

    private static final ForgeConfigSpec SPEC = Config.BUILDER.build();

    private Config() {
    }

    static ForgeConfigSpec spec() {
        return Config.SPEC;
    }

    static Path cacheFile() {
        return FMLPaths.CONFIGDIR.get().resolve("remotewhitelist-cache.json");
    }

    static RemoteWhitelistConfig snapshot() {
        return new RemoteWhitelistConfig(
            Config.ENABLED.get(),
            Config.URL.get(),
            Config.FORMAT.get(),
            Config.POLL_INTERVAL_SECONDS.get(),
            Config.LOOKUP_RETRIES.get(),
            new WsReloader.Settings(
                Config.WS_URL.get(),
                Config.WS_API_KEY.get(),
                Config.WS_EVENT_TYPES.get(),
                Config.WS_SUBSCRIBE.get(),
                Config.WS_RECONNECT.get()));
    }
}
