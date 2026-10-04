package com.qiushui1012.mod.remotewhitelist;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.qiushui1012.mod.remotewhitelist.util.Pattern;
import com.qiushui1012.mod.remotewhitelist.whitelist.AuthlibUuidLookup;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistManager;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistStore;
import com.qiushui1012.mod.remotewhitelist.whitelist.WsReloader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;

/**
 * RemoteWhitelist 通过 HTTP 提供的一份 JSON 文档来同步服务器的白名单（配置见
 * {@code remotewhitelist-server.toml}）。配置了 {@code wsUrl} 时还会订阅一个
 * WebSocket，收到匹配事件后触发一次重新拉取。
 *
 * <p>本类是平台无关的核心；各平台的入口类（NeoForge / Forge 的 {@code @Mod} 类、
 * Fabric 的 {@code ModInitializer}）只负责把生命周期事件转发到这里，并调用
 * {@link Config} 读取配置。</p>
 */
public final class RemoteWhitelist {

    public static final String MOD_ID = "remotewhitelist";

    @Nullable
    private static volatile RemoteWhitelistManager manager;

    @Nullable
    private static volatile WsReloader wsReloader;

    private RemoteWhitelist() {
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

    /** 服务端启动时调用：读取配置并启动拉取与（可选的）WebSocket 订阅。 */
    public static synchronized void onServerStarted(MinecraftServer server) {
        if (RemoteWhitelist.manager != null) {
            return;
        }
        RemoteWhitelistConfig config = Config.snapshot();
        Path cacheFile = Config.cacheFile();
        RemoteWhitelistManager created = new RemoteWhitelistManager(
            RemoteWhitelist.configAccess(config, cacheFile),
            new RemoteWhitelistStore(cacheFile),
            new AuthlibUuidLookup(server, config.lookupRetries())
        );
        created.start();
        RemoteWhitelist.manager = created;
        if (!config.wsUrl().trim().isEmpty()) {
            //#if JAVA >= 11
            WsReloader reloader = new com.qiushui1012.mod.remotewhitelist.whitelist.WebSocketReloader(
                config.wsUrl(), config.wsApiKey(), config.wsEventTypes(), config.wsReconnect(),
                created::refreshNow);
            //#else
            //$$ WsReloader reloader = new com.qiushui1012.mod.remotewhitelist.whitelist.LegacyWebSocketReloader(
            //$$     config.wsUrl(), config.wsApiKey(), config.wsEventTypes(), config.wsReconnect(),
            //$$     created::refreshNow);
            //#endif
            RemoteWhitelist.wsReloader = reloader;
            reloader.start();
        }
    }

    /** 服务端停止时调用。可安全地多次调用。 */
    public static synchronized void onServerStopping() {
        WsReloader reloader = RemoteWhitelist.wsReloader;
        RemoteWhitelist.wsReloader = null;
        if (reloader != null) {
            reloader.close();
        }
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        RemoteWhitelist.manager = null;
        if (current != null) {
            current.stop();
        }
    }

    /** 注册 {@code /remotewhitelist reload|status|query}。 */
    public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        // 1.21.9 起权限判定收 PermissionCheck，旧版本的等价写法见 {@link #adminPermission()}。
        Predicate<CommandSourceStack> admin = Commands.hasPermission(Commands.LEVEL_ADMINS);
        dispatcher.register(Commands.literal(RemoteWhitelist.MOD_ID)
            .then(Commands.literal("reload")
                .requires(admin)
                .executes(RemoteWhitelist::reload))
            .then(Commands.literal("status")
                .requires(admin)
                .executes(RemoteWhitelist::status))
            .then(Commands.literal("query")
                .requires(admin)
                .then(Commands.argument("player", StringArgumentType.word())
                    .executes(RemoteWhitelist::query))));
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        current.refreshNow();
        RemoteWhitelist.sendSuccess(context, "Remote whitelist reload requested", true);
        return 1;
    }

    private static int status(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        RemoteWhitelistManager.Status status = current.status();
        RemoteWhitelist.sendSuccess(context,
            "Remote whitelist: " + status.size + " entr" + (status.size == 1 ? "y" : "ies")
                + (status.degraded ? " (from cache)" : "")
                + (status.lastSucceeded ? ", last refresh ok" : ", last refresh FAILED")
                + (status.lastError.isEmpty() ? "" : ", error: " + status.lastError), false);
        return 1;
    }

    private static int query(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = RemoteWhitelist.manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        String name = StringArgumentType.getString(context, "player");
        RemoteWhitelistStore store = current.store();
        boolean onRemote = store.containsPlayerName(name);
        RemoteWhitelist.sendSuccess(context,
            "Player '" + name + "' " + (onRemote ? "IS" : "is NOT") + " on the remote whitelist", false);
        return 1;
    }

    /**
     * pattern 定义：{@code Commands.hasPermission(Commands.LEVEL_ADMINS)} 在旧版本上的等价写法。
     *
     * <p>1.21.9 起权限判定收 {@code PermissionCheck}，返回可直接使用的
     * {@code Predicate}；更早的版本收 int 权限等级，且要自己包一层 lambda 取
     * {@code CommandSourceStack}。</p>
     */
    @Pattern
    private static Predicate<CommandSourceStack> adminPermission() {
        //#if MC >= 1_21_09
        return Commands.hasPermission(Commands.LEVEL_ADMINS);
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
     * pattern 定义：{@code Component.literal(message)} 在 1.19 之前的等价写法。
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

    private static RemoteWhitelistManager.ConfigAccess configAccess(
        RemoteWhitelistConfig config, Path cacheFile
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
}
