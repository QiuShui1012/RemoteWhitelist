package com.qiushui1012.mod.remotewhitelist;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.javafmlmod.FMLModContainer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/** NeoForge 入口，注册配置、服务端生命周期事件和命令。 */
@Mod(RemoteWhitelist.MOD_ID)
public final class RemoteWhitelistMod {

    public RemoteWhitelistMod(FMLModContainer container) {
        // 配置包含 wsApiKey，必须使用不向客户端同步的实例配置，并保留原文件名。
        String fileName = "remotewhitelist-server.toml";
        //#if MC >= 26_00_00
        container.registerConfig(RemoteWhitelistMod.configType(), Config.spec(), fileName);
        //#elseif MC >= 1_20_06
        //$$ container.registerConfig(ModConfig.Type.COMMON, Config.spec(), fileName);
        //#else
        //$$ net.neoforged.fml.ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.spec(), fileName);
        //#endif
        NeoForge.EVENT_BUS.register(this);
    }

    //#if MC >= 26_00_00
    // 26.3 构件还支持 26.1 和 26.2，这些版本的实例配置名为 COMMON，26.3 起名为 LOCAL。
    private static ModConfig.Type configType() {
        for (ModConfig.Type type : ModConfig.Type.values()) {
            String name = type.name();
            if ("LOCAL".equals(name) || "COMMON".equals(name)) {
                return type;
            }
        }
        throw new IllegalStateException("ModConfig.Type has neither LOCAL nor COMMON");
    }
    //#endif

    @SubscribeEvent
    public void onServerStarted(ServerStartedEvent event) {
        RemoteWhitelist.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(ServerStoppingEvent event) {
        RemoteWhitelist.onServerStopping();
    }

    @SubscribeEvent
    public void onRegisterCommands(RegisterCommandsEvent event) {
        RemoteWhitelist.registerCommands(event.getDispatcher());
    }
}
