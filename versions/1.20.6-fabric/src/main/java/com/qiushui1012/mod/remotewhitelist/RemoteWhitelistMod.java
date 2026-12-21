package com.qiushui1012.mod.remotewhitelist;

import net.fabricmc.api.ModInitializer;

/** Fabric 入口，注册生命周期回调和命令。 */
public final class RemoteWhitelistMod implements ModInitializer {

    @Override
    public void onInitialize() {
        Config.load();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTED
            .register(RemoteWhitelist::onServerStarted);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING
            .register(server -> RemoteWhitelist.onServerStopping());
        RemoteWhitelistMod.registerCommands();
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
