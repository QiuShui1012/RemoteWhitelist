package com.qiushui1012.mod.remotewhitelist;

import java.nio.file.Path;
import java.util.UUID;

import javax.annotation.Nullable;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.qiushui1012.mod.remotewhitelist.whitelist.AuthlibUuidLookup;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistManager;
import com.qiushui1012.mod.remotewhitelist.whitelist.RemoteWhitelistStore;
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

/**
 * RemoteWhitelist keeps the server's whitelist synchronised with a JSON document
 * served over HTTP (see the {@code remotewhitelist-server.toml} config).
 */
@Mod(RemoteWhitelist.MOD_ID)
public final class RemoteWhitelist {
    public static final String MOD_ID = "remotewhitelist";

    @Nullable
    private static volatile RemoteWhitelistManager manager;

    public RemoteWhitelist(FMLModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, Config.spec());
        NeoForge.EVENT_BUS.register(this);
    }

    /**
     * Whether the given uuid is on the currently loaded remote whitelist. Returns
     * {@code false} when the remote whitelist is empty so that only the vanilla list
     * decides, and when the uuid is unknown.
     */
    public static boolean isRemoteWhitelisted(UUID uuid) {
        RemoteWhitelistManager current = manager;
        if (current == null) {
            return false;
        }
        RemoteWhitelistStore store = current.store();
        return store.size() > 0 && store.contains(uuid);
    }

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        startManager(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        stopManager();
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        registerCommands(event.getDispatcher());
    }

    private void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
        //#if MC >= 26_01_02
        //$$ java.util.function.Predicate<CommandSourceStack> admin =
        //$$     net.minecraft.commands.Commands.hasPermission(net.minecraft.commands.Commands.LEVEL_ADMINS);
        //#else
        java.util.function.Predicate<CommandSourceStack> admin = source ->
            source.hasPermission(net.minecraft.commands.Commands.LEVEL_ADMINS);
        //#endif
        dispatcher.register(Commands.literal(MOD_ID)
            .then(Commands.literal("reload")
                .requires(admin)
                .executes(this::reload))
            .then(Commands.literal("status")
                .requires(admin)
                .executes(this::status))
            .then(Commands.literal("query")
                .requires(admin)
                .then(Commands.argument("player", StringArgumentType.word())
                    .executes(this::query))));
    }

    private int reload(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        current.refreshNow();
        context.getSource().sendSuccess(() -> Component.literal("Remote whitelist reload requested"), true);
        return 1;
    }

    private int status(CommandContext<CommandSourceStack> context) {
        RemoteWhitelistManager current = manager;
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
        RemoteWhitelistManager current = manager;
        if (current == null) {
            context.getSource().sendFailure(Component.literal("Remote whitelist is not running"));
            return 0;
        }
        String name = StringArgumentType.getString(context, "player");
        RemoteWhitelistStore store = current.store();
        boolean onRemote = store.containsPlayerName(name);
        context.getSource().sendSuccess(() -> Component.literal(
            "Player '" + name + "' " + (onRemote ? "IS" : "is NOT") + " on the remote whitelist"), false);
        return 1;
    }

    private synchronized void startManager(MinecraftServer server) {
        if (manager != null) {
            return;
        }
        Config.RemoteWhitelistConfig config = Config.snapshot();
        Path cacheFile = Config.cacheFile();
        RemoteWhitelistManager.ConfigAccess access = configAccess(config, cacheFile);
        manager = new RemoteWhitelistManager(access, new RemoteWhitelistStore(cacheFile), new AuthlibUuidLookup(server));
        manager.start();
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
        if (manager != null) {
            manager.stop();
            manager = null;
        }
    }
}
