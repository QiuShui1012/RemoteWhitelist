package com.qiushui1012.mod.remotewhitelist;

import net.fabricmc.api.ModInitializer;
import net.minecraft.server.MinecraftServer;

/**
 * Fabric 侧入口（1.14.4–26.3）：注册生命周期回调与命令，并把它们转发给平台无关的
 * {@link RemoteWhitelist} 核心。
 *
 * <p>{@code fabric-command-api} 在 1.19 引入了 v2 回调（多出 registry access 与
 * 运行环境两个参数），因此命令注册按下界分成两段。</p>
 */
public final class RemoteWhitelistMod implements ModInitializer {

    @Override
    public void onInitialize() {
        Config.load();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED
            .register(RemoteWhitelistMod::onServerStarted);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING
            .register(RemoteWhitelistMod::onServerStopping);
        RemoteWhitelistMod.registerCommands();
    }

    private static void onServerStarted(MinecraftServer server) {
        RemoteWhitelist.onServerStarted(server);
    }

    private static void onServerStopping(MinecraftServer server) {
        RemoteWhitelist.onServerStopping();
    }

    private static void registerCommands() {
        //#if MC >= 1_19_00
        net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register(
            (dispatcher, registryAccess, environment) -> RemoteWhitelist.registerCommands(dispatcher));
        //#else
        //$$ net.fabricmc.fabric.api.command.v1.CommandRegistrationCallback.EVENT.register(
        //$$     (dispatcher, dedicated) -> RemoteWhitelist.registerCommands(dispatcher));
        //#endif
    }
}
