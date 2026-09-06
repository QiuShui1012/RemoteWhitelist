package com.qiushui1012.mod.remotewhitelist;

import java.nio.file.Path;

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
            Config.LOOKUP_RETRIES.get());
    }

    /** 与白名单 manager 相关的配置值的不可变快照。 */
    public record RemoteWhitelistConfig(
        boolean enabled, String url, String format, int pollIntervalSeconds, int lookupRetries
    ) {
    }
}
