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

/**
 * Forge 侧入口（1.14–1.20.6）：注册配置并把生命周期事件转发给平台无关的
 * {@link RemoteWhitelist} 核心。
 *
 * <p>Forge 的服务端事件类换过三次包名，因此按下界分成三段；命令注册在 1.14/1.15 上
 * 还没有 {@code RegisterCommandsEvent}，改为在 {@code FMLServerStartingEvent} 里
 * 取 dispatcher。</p>
 */
@Mod(RemoteWhitelist.MOD_ID)
public final class RemoteWhitelistMod {

    //#if MC < 1_15_02
    //$$ private static final Logger LOGGER = LogManager.getLogger(RemoteWhitelistMod.class);
    //#endif

    public RemoteWhitelistMod() {
        //#if MC < 1_15_02
        //$$ RemoteWhitelistMod.warnIfMixinMissing();
        //#endif
        ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, Config.spec());
        MinecraftForge.EVENT_BUS.register(this);
    }

    //#if MC < 1_15_02
    //$$ /**
    //$$  * 1.14.4 的 Forge 自身不带 Mixin（1.15.2 起才随游戏提供），本节点只能靠用户安装的
    //$$  * MixinBootstrap 启动 Mixin。缺了它 {@code PlayerListMixin} 不会生效，而 Forge 侧又
    //$$  * 不存在能在原版白名单判定之前介入的事件，因此这里显式提示一次。
    //$$  */
    //$$ private static void warnIfMixinMissing() {
    //$$     try {
    //$$         Class.forName("org.spongepowered.asm.mixin.MixinEnvironment", false,
    //$$             RemoteWhitelistMod.class.getClassLoader());
    //$$     } catch (ClassNotFoundException e) {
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
