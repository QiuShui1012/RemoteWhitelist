package com.qiushui1012.mod.remotewhitelist.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.qiushui1012.mod.remotewhitelist.RemoteWhitelist;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.players.PlayerList;

/**
 * 原版白名单拒绝登录时，再检查远程白名单。原版放行时保留原结果。
 *
 * <p>专用服务器的 {@link DedicatedPlayerList} 重写了 {@code isWhiteListed}，
 * 没有调用 {@link PlayerList} 的实现，因此需要同时向两个类注入。</p>
 *
 * <p>Forge 1.14.4 需要额外安装 MixinBootstrap 才能加载此注入。</p>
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
