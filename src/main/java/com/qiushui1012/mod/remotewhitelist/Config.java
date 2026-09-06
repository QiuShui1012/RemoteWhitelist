package com.qiushui1012.mod.remotewhitelist;

import java.nio.file.Path;

import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server-side configuration of the remote whitelist. */
public final class Config {

    public static final String DEFAULT_FORMAT = "[{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]";

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.BooleanValue ENABLED = BUILDER
        .comment(
            "Whether the remote whitelist is active. When false the mod does nothing and the",
            "vanilla whitelist behaviour is left untouched.")
        .define("enabled", true);

    public static final ModConfigSpec.ConfigValue<String> URL = BUILDER
        .comment(
            "URL that serves the whitelist data as JSON. Leave empty to disable remote",
            "whitelisting.",
            "Example: https://example.com/whitelist.json")
        .define("url", "");

    public static final ModConfigSpec.ConfigValue<String> FORMAT = BUILDER
        .comment(
            "Format template describing how to read the data served by the url.",
            "The template is a JSON document containing placeholders. Arrays in the",
            "template are walked element by element; <name> and <uuid> mark where the",
            "player name / uuid come from.",
            "Default (vanilla-style list): [{\"name\":\"<name>\",\"uuid\":\"<uuid>\"}]",
            "Names only: {\"minecraft_ids\":[\"<name>\"]}",
            "When the format contains no <uuid>, the mod resolves every <name> against",
            "Mojang's session API.")
        .define("format", DEFAULT_FORMAT);

    public static final ModConfigSpec.IntValue POLL_INTERVAL_SECONDS = BUILDER
        .comment(
            "Refresh the remote whitelist every this many seconds. 0 disables periodic",
            "refreshing (fetch happens on server start and via the reload command).")
        .defineInRange("pollIntervalSeconds", 0, 0, 86_400);

    private static final ModConfigSpec SPEC = BUILDER.build();

    private Config() {
    }

    public static ModConfigSpec spec() {
        return SPEC;
    }

    /** Config directory-relative cache file for the last successful whitelist. */
    public static Path cacheFile() {
        return FMLPaths.CONFIGDIR.get().resolve("remotewhitelist-cache.json");
    }

    /** Live values copied for use by the manager. */
    public static RemoteWhitelistConfig snapshot() {
        return new RemoteWhitelistConfig(
            ENABLED.get(),
            URL.get(),
            FORMAT.get(),
            POLL_INTERVAL_SECONDS.get());
    }

    /** Immutable snapshot of the config values relevant to the whitelist manager. */
    public record RemoteWhitelistConfig(boolean enabled, String url, String format, int pollIntervalSeconds) {
    }
}
