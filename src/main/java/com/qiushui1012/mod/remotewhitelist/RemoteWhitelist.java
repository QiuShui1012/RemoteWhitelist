package com.qiushui1012.mod.remotewhitelist;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.qiushui1012.mod.remotewhitelist.util.Pattern;
import com.qiushui1012.mod.remotewhitelist.whitelist.AuthlibUuidLookup;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistStore;
import com.qiushui1012.mod.remotewhitelist.whitelist.WhitelistRefresh;
import com.qiushui1012.mod.remotewhitelist.whitelist.WsReloader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.util.UUID;
import java.util.function.Predicate;

import org.jspecify.annotations.Nullable;

/**
 * 通过 HTTP 同步远程白名单，并在收到匹配的 WebSocket 事件时重新拉取。
 *
 * <p>本类是平台无关的核心；各平台的入口类（NeoForge / Forge 的 {@code @Mod} 类、
 * Fabric 的 {@code ModInitializer}）只负责把生命周期事件转发到这里，并调用
 * {@link Config} 读取配置。</p>
 */
public final class RemoteWhitelist {

    static final String MOD_ID = "remotewhitelist";

    @Nullable
    private static volatile WhitelistRefresh refresh;

    @Nullable
    private static volatile WsReloader wsReloader;

    private RemoteWhitelist() {
    }

    /**
     * 优先按 UUID 匹配。离线服务器收到的 UUID 可能与正版账号不同，因此还要核对登录名。
     */
    public static boolean isRemoteWhitelisted(UUID uuid, String name) {
        WhitelistRefresh current = RemoteWhitelist.refresh;
        if (current == null) {
            return false;
        }
        RemoteWhitelistStore store = current.store();
        return store.size() > 0 && (store.contains(uuid) || store.containsPlayerName(name));
    }

    /** 服务端启动时调用：读取配置并启动拉取与（可选的）WebSocket 订阅。 */
    static synchronized void onServerStarted(MinecraftServer server) {
        if (RemoteWhitelist.refresh != null) {
            return;
        }
        RemoteWhitelistConfig config = Config.snapshot();
        WhitelistRefresh created = new WhitelistRefresh(
            config,
            new RemoteWhitelistStore(Config.cacheFile()),
            new AuthlibUuidLookup(server, config.lookupRetries)
        );
        created.start();
        RemoteWhitelist.refresh = created;
        if (config.enabled() && config.subscription.enabled()) {
            WsReloader reloader = WsReloader.create(config.subscription, created::refreshNow);
            RemoteWhitelist.wsReloader = reloader;
            reloader.start();
        }
    }

    /** 服务端停止时调用。可安全地多次调用。 */
    static synchronized void onServerStopping() {
        WsReloader reloader = RemoteWhitelist.wsReloader;
        RemoteWhitelist.wsReloader = null;
        if (reloader != null) {
            reloader.close();
        }
        WhitelistRefresh current = RemoteWhitelist.refresh;
        RemoteWhitelist.refresh = null;
        if (current != null) {
            current.stop();
        }
    }

    /** 注册 {@code /remotewhitelist reload|status|query}。 */
    static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        Predicate<CommandSourceStack> admin = RemoteWhitelist.adminPermission();
        // 26.4 起，服务端在构建命令树时要求参数实现 SerializableArgument。
        //#if MC >= 26_04_00
        ArgumentType<String> player = net.minecraft.commands.arguments.StringArgument.word();
        //#else
        //$$ ArgumentType<String> player = com.mojang.brigadier.arguments.StringArgumentType.word();
        //#endif
        dispatcher.register(Commands.literal(RemoteWhitelist.MOD_ID)
            .then(Commands.literal("reload")
                .requires(admin)
                .executes(RemoteWhitelist::reload))
            .then(Commands.literal("status")
                .requires(admin)
                .executes(RemoteWhitelist::status))
            .then(Commands.literal("query")
                .requires(admin)
                .then(Commands.argument("player", player)
                    .executes(RemoteWhitelist::query))));
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        WhitelistRefresh current = RemoteWhitelist.refresh;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        current.refreshNow();
        RemoteWhitelist.sendSuccess(context, "Remote whitelist reload requested", true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        WhitelistRefresh current = RemoteWhitelist.refresh;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        WhitelistRefresh.Status status = current.status();
        RemoteWhitelist.sendSuccess(context,
            "Remote whitelist: " + status.size + " entr" + (status.size == 1 ? "y" : "ies")
                + (status.degraded ? " (from cache)" : "")
                + (status.lastSucceeded ? ", last refresh ok" : ", last refresh FAILED")
                + (status.lastError.isEmpty() ? "" : ", error: " + status.lastError), false);
        return 1;
    }

    private static int query(CommandContext<CommandSourceStack> context) {
        WhitelistRefresh current = RemoteWhitelist.refresh;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        String name = context.getArgument("player", String.class);
        RemoteWhitelistStore store = current.store();
        boolean onRemote = store.containsPlayerName(name);
        RemoteWhitelist.sendSuccess(context,
            "Player '" + name + "' " + (onRemote ? "IS" : "is NOT") + " on the remote whitelist", false);
        return 1;
    }

    // 26.4 将权限常量移到 CommandPermissionLevels，1.21.9 之前由命令源检查整数等级。
    private static Predicate<CommandSourceStack> adminPermission() {
        //#if MC >= 26_04_00
        return Commands.hasPermission(net.minecraft.commands.CommandPermissionLevels.LEVEL_ADMINS);
        //#elseif MC >= 1_21_09
        //$$ return Commands.hasPermission(Commands.LEVEL_ADMINS);
        //#elseif MC >= 1_17_01
        //$$ return source -> source.hasPermission(Commands.LEVEL_ADMINS);
        //#else
        //$$ return source -> source.hasPermission(3);
        //#endif
    }

    private static void sendSuccess(CommandContext<CommandSourceStack> context, String message,
        boolean broadcastToOps) {
        //#if MC >= 1_20_02
        // 1.20.2 起 sendSuccess 接收 Supplier，以便延迟构造消息。
        context.getSource().sendSuccess(() -> Component.literal(message), broadcastToOps);
        //#else
        //$$ context.getSource().sendSuccess(Component.literal(message), broadcastToOps);
        //#endif
    }

    /**
     * 预处理器用此方法将文本组件转换成当前版本支持的形式。
     *
     * <p>{@code Component.literal} 是 1.19 才加入的，更早的版本要用 {@code TextComponent}
     * 的构造器（该构造器在 1.19 被移除）。源码里直接写 {@code Component.literal(message)}，
     * 为旧版本预处理时会被替换成下面的 {@code //$$} 分支。</p>
     */
    @Pattern
    private static Component text(String message) {
        //#if MC >= 1_19_00
        return Component.literal(message);
        //#else
        //$$ return new net.minecraft.network.chat.TextComponent(message);
        //#endif
    }
}
