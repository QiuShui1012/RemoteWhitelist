package com.qiushui1012.mod.remotewhitelist;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.javafmlmod.FMLModContainer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * NeoForge 侧入口：注册配置并把生命周期事件转发给平台无关的
 * {@link RemoteWhitelist} 核心。
 */
@Mod(RemoteWhitelist.MOD_ID)
public final class RemoteWhitelistMod {

    public RemoteWhitelistMod(FMLModContainer container) {
        //#if MC >= 26_00_00
        container.registerConfig(RemoteWhitelistMod.configType(), Config.spec(), "remotewhitelist-server.toml");
        //#elseif MC >= 1_20_06
        //$$ container.registerConfig(ModConfig.Type.SERVER, Config.spec());
        //#else
        //$$ net.neoforged.fml.ModLoadingContext.get().registerConfig(ModConfig.Type.SERVER, Config.spec());
        //#endif
        NeoForge.EVENT_BUS.register(this);
    }

    //#if MC >= 26_00_00
    /**
     * 取 26.x 这条线上可用的配置类型。
     *
     * <p>26.3（FancyModLoader 12）把 {@code ModConfig.Type} 的常量换了名字：{@code COMMON}
     * 变成 {@code LOCAL}、{@code SERVER} 变成 {@code SYNCED}。本构件声明支持 26.1–26.3，
     * 直接写常量会让另一侧在运行时报 {@code NoSuchFieldError}，所以按名字取。</p>
     *
     * <p>取的是 {@code COMMON}/{@code LOCAL}（实例级、不同步）而不是
     * {@code SERVER}/{@code SYNCED}：后者从 26.3 起会把整份配置同步给每个连入的客户端，
     * 而本配置里有 {@code wsApiKey}。显式传文件名是为了让 26.1–26.3 落在同一个文件上
     * （否则 26.3 起会变成 {@code remotewhitelist-LOCAL.toml}）。</p>
     */
    private static ModConfig.Type configType() {
        for (String name : new String[]{"COMMON", "LOCAL"}) {
            try {
                return (ModConfig.Type) ModConfig.Type.class.getField(name).get(null);
            } catch (NoSuchFieldException | IllegalAccessException ignored) {
                // 这个 era 没有该常量，试下一个候选名。
            }
        }
        throw new IllegalStateException("ModConfig.Type has neither COMMON nor LOCAL");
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
