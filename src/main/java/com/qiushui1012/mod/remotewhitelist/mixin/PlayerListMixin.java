package com.qiushui1012.mod.remotewhitelist.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.qiushui1012.mod.remotewhitelist.RemoteWhitelist;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.players.PlayerList;

/**
 * 让远程白名单像原版白名单一样把关登录。
 *
 * <p>远程白名单与原版白名单按“或”求值：远程白名单为空时，原版行为完全不被改动；
 * 非空时，玩家只要在<em>任意</em>一个名单上即可通过。原版白名单被禁用时本模组也
 * 不干预。</p>
 *
 * <p>注入点在 {@code isWhiteListed} 的返回处：原版已经放行（例如白名单被禁用）时
 * 不必再查远程名单，原版判定为拒绝时才回落到远程名单。</p>
 *
 * <p>{@link DedicatedPlayerList} 重写了 {@code isWhiteListed} 且不调用父类实现，而专用
 * 服务器用的正是它：{@code canPlayerLogin} 里的调用会落在子类上，只注入
 * {@link PlayerList} 的话处理器永远不会执行，因此两个目标都要列上。多目标 mixin 不
 * 允许带可重映射的 {@code @Shadow}，这也是本类不再影子声明 {@code isUsingWhitelist}
 * 的原因。</p>
 *
 * <p>Forge 直到 1.15.2 才随游戏提供 Mixin，1.14.4 的 Forge 需要用户额外安装
 * MixinBootstrap（见 {@code versions/build.gradle} 里的说明）本类才会生效，
 * 否则模组会在启动日志里给出提示。</p>
 */
@Mixin({PlayerList.class, DedicatedPlayerList.class})
public abstract class PlayerListMixin {

    @Inject(method = "isWhiteListed", at = @At("RETURN"), cancellable = true)
    private void allowRemoteWhitelisted(
        // 1.21.9 起 isWhiteListed 收的是 NameAndId（GameProfile 的 record 化替代）。
        //#if MC < 1_21_09
        //$$ com.mojang.authlib.GameProfile player,
        //#else
        net.minecraft.server.players.NameAndId player,
        //#endif
        CallbackInfoReturnable<Boolean> cir
    ) {
        if (
            !cir.getReturnValueZ()
            && RemoteWhitelist.isRemoteWhitelisted(
                //#if MC < 1_21_09
                //$$ player.getId(),
                //$$ player.getName()
                //#else
                player.id(),
                player.name()
                //#endif
            )
        ) {
            cir.setReturnValue(true);
        }
    }
}
