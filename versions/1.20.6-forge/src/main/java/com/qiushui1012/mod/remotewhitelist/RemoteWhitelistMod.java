package com.qiushui1012.mod.remotewhitelist;

import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
//#if MC < 1_15_02
//$$ import org.apache.logging.log4j.LogManager;
//$$ import org.apache.logging.log4j.Logger;
//#endif

/** Forge 入口，注册配置、生命周期事件和命令。 */
@Mod(RemoteWhitelist.MOD_ID)
public final class RemoteWhitelistMod {

    //#if MC < 1_15_02
    //$$ private static final Logger LOGGER = LogManager.getLogger(RemoteWhitelistMod.class);
    //#endif

    public RemoteWhitelistMod() {
        //#if MC < 1_15_02
        //$$ RemoteWhitelistMod.warnIfMixinMissing();
        //#endif
        // SERVER 配置会在登录时把 wsApiKey 一并发送给客户端。
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.spec(), "remotewhitelist-server.toml");
        MinecraftForge.EVENT_BUS.register(this);
    }

    //#if MC < 1_15_02
    //$$ /** 1.14.4 不提供 Mixin，缺少 MixinBootstrap 时远程白名单无法拦截登录。 */
    //$$ private static void warnIfMixinMissing() {
    //$$     if (RemoteWhitelistMod.class.getResource(
    //$$         "/org/spongepowered/asm/mixin/MixinEnvironment.class") == null) {
    //$$         RemoteWhitelistMod.LOGGER.error(
    //$$             "Mixin is missing: Forge 1.14.4 does not ship Mixin, so this mod needs "
    //$$                 + "MixinBootstrap (https://modrinth.com/mod/mixinbootstrap) installed in the "
    //$$                 + "mods folder. Without it the remote whitelist cannot gate logins.");
    //$$     }
    //$$ }
    //#endif

    //#if MC >= 1_18_02
    @SubscribeEvent
    public void onServerStarted(net.minecraftforge.event.server.ServerStartedEvent event) {
        RemoteWhitelist.onServerStarted(event.getServer());
    }

    @SubscribeEvent
    public void onServerStopping(net.minecraftforge.event.server.ServerStoppingEvent event) {
        RemoteWhitelist.onServerStopping();
    }
    //#elseif MC >= 1_17_01
    //$$ @SubscribeEvent
    //$$ public void onServerStarted(net.minecraftforge.fmlserverevents.FMLServerStartedEvent event) {
    //$$     RemoteWhitelist.onServerStarted(event.getServer());
    //$$ }
    //$$
    //$$ @SubscribeEvent
    //$$ public void onServerStopping(net.minecraftforge.fmlserverevents.FMLServerStoppingEvent event) {
    //$$     RemoteWhitelist.onServerStopping();
    //$$ }
    //#else
    //$$ @SubscribeEvent
    //$$ public void onServerStarted(net.minecraftforge.fml.event.server.FMLServerStartedEvent event) {
    //$$     RemoteWhitelist.onServerStarted(event.getServer());
    //$$ }
    //$$
    //$$ @SubscribeEvent
    //$$ public void onServerStopping(net.minecraftforge.fml.event.server.FMLServerStoppingEvent event) {
    //$$     RemoteWhitelist.onServerStopping();
    //$$ }
    //#endif

    //#if MC >= 1_16_05
    @SubscribeEvent
    public void onRegisterCommands(net.minecraftforge.event.RegisterCommandsEvent event) {
        RemoteWhitelist.registerCommands(event.getDispatcher());
    }
    //#else
    //$$ @SubscribeEvent
    //$$ public void onServerStarting(net.minecraftforge.fml.event.server.FMLServerStartingEvent event) {
    //$$     RemoteWhitelist.registerCommands(event.getCommandDispatcher());
    //$$ }
    //#endif
}
