package com.qiushui1012.mod.remotewhitelist;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.qiushui1012.mod.remotewhitelist.whitelist.AuthlibUuidLookup;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistManager;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistStore;
import com.qiushui1012.mod.remotewhitelist.whitelist.WebSocketReloader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.javafmlmod.FMLModContainer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

import java.nio.file.Path;
import java.util.UUID;
import javax.annotation.Nullable;

/**
 * RemoteWhitelist 通过 HTTP 提供的一份 JSON 文档来同步服务器的白名单（配置见
 * {@code remotewhitelist-server.toml}）。配置了 {@code wsUrl} 时还会订阅一个
 * WebSocket，收到匹配事件后触发一次重新拉取。
 */
@Mod(RemoteWhitelist.MOD_ID)
public final class RemoteWhitelist {
    public static final String MOD_ID = "remotewhitelist";

    @Nullable
    private static volatile RemoteWhitelistManager manager;

    @Nullable
    private WebSocketReloader wsReloader;

    public RemoteWhitelist(FMLModContainer container) {
        //#if MC >= 26_03_00
        //$$ container.registerConfig(ModConfig.Type.SYNCED, Config.spec());
        //#else
        container.registerConfig(ModConfig.Type.SERVER, Config.spec());
        //#endif
        NeoForge.EVENT_BUS.register(this);
    }

    /**
     * 给定的玩家（uuid 与登录名）是否在当前的远程白名单上。匹配参考原版
     * {@code UserWhiteList}：以 uuid 为主键；uuid 不命中时（离线服上登录 uuid 是按
     * 离线算法生成的，而远程“仅名字”条目存的是正版 uuid）回退按登录名比对条目名。
     * 远程白名单为空（此时只有原版白名单生效）时返回 {@code false}。
     */
    public static boolean isRemoteWhitelisted(UUID uuid, String name) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            return false;
        }
        RemoteWhitelistStore store = current.store();
        return store.size() > 0 && (store.contains(uuid) || store.containsPlayerName(name));
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        this.startManager(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        this.stopManager();
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        this.registerCommands(event.getDispatcher());
    }

    private void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        //#if MC < 26_01_02
        //$$ java.util.function.Predicate<CommandSourceStack> admin = source ->
        //$$     source.hasPermission(net.minecraft.commands.Commands.LEVEL_ADMINS);
        //#else
        java.util.function.Predicate<CommandSourceStack> admin =
            net.minecraft.commands.Commands.hasPermission(
                new net.minecraft.server.permissions.PermissionCheck.Require(
                    net.minecraft.server.permissions.Permissions.COMMANDS_ADMIN));
        //#endif
        //#if MC < 26_04_00
        com.mojang.brigadier.arguments.ArgumentType<String> playerArg =
            com.mojang.brigadier.arguments.StringArgumentType.word();
        //#else
        //$$ com.mojang.brigadier.arguments.ArgumentType<String> playerArg =
        //$$     net.minecraft.commands.arguments.StringArgument.word();
        //#endif
        dispatcher.register(Commands.literal(RemoteWhitelist.MOD_ID)
            .then(Commands.literal("reload")
                .requires(admin)
                .executes(this::reload))
            .then(Commands.literal("status")
                .requires(admin)
                .executes(this::status))
            .then(Commands.literal("query")
                .requires(admin)
                .then(Commands.argument("player", playerArg)
                    .executes(this::query))));
    }

    private int reload(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        current.refreshNow();
        context.getSource().sendSuccess(() -> Component.literal("Remote whitelist reload requested"), true);
        return 1;
    }

    private int status(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        RemoteWhitelistManager.Status status = current.status();
        context.getSource().sendSuccess(() -> Component.literal(
            "Remote whitelist: " + status.size + " entr" + (status.size == 1 ? "y" : "ies")
                + (status.degraded ? " (from cache)" : "")
                + (status.lastSucceeded ? ", last refresh ok" : ", last refresh FAILED")
                + (status.lastError.isEmpty() ? "" : ", error: " + status.lastError)), false);
        return 1;
    }

    private int query(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        //#if MC < 26_04_00
        String name = com.mojang.brigadier.arguments.StringArgumentType.getString(context, "player");
        //#else
        //$$ String name = net.minecraft.commands.arguments.StringArgument.getString(context, "player");
        //#endif
        RemoteWhitelistStore store = current.store();
        boolean onRemote = store.containsPlayerName(name);
        context.getSource().sendSuccess(() -> Component.literal(
            "Player '" + name + "' " + (onRemote ? "IS" : "is NOT") + " on the remote whitelist"), false);
        return 1;
    }

    private synchronized void startManager(MinecraftServer server) {
        if (RemoteWhitelist.manager != null) {
            return;
        }
        Config.RemoteWhitelistConfig config = Config.snapshot();
        Path cacheFile = Config.cacheFile();
        RemoteWhitelistManager.ConfigAccess access = RemoteWhitelist.configAccess(config, cacheFile);
        RemoteWhitelist.manager = new RemoteWhitelistManager(
            access,
            new RemoteWhitelistStore(cacheFile),
            new AuthlibUuidLookup(server, config.lookupRetries())
        );
        RemoteWhitelist.manager.start();
        if (!config.wsUrl().isBlank()) {
            this.wsReloader = new WebSocketReloader(
                config.wsUrl(),
                config.wsApiKey(),
                config.wsEventTypes(),
                config.wsSubscribe(),
                config.wsReconnect(),
                RemoteWhitelist.manager::refreshNow
            );
            this.wsReloader.start();
        }
    }

    private static RemoteWhitelistManager.ConfigAccess configAccess(
        Config.RemoteWhitelistConfig config, Path cacheFile
    ) {
        return new RemoteWhitelistManager.ConfigAccess() {
            @Override
            public boolean enabled() {
                return config.enabled();
            }

            @Override
            public String url() {
                return config.url();
            }

            @Override
            public String format() {
                return config.format();
            }

            @Override
            public int pollIntervalSeconds() {
                return config.pollIntervalSeconds();
            }

            @Override
            public Path cacheFile() {
                return cacheFile;
            }
        };
    }

    private synchronized void stopManager() {
        if (RemoteWhitelist.manager != null) {
            RemoteWhitelist.manager.stop();
            RemoteWhitelist.manager = null;
        }
        if (this.wsReloader != null) {
            this.wsReloader.close();
            this.wsReloader = null;
        }
    }
}
