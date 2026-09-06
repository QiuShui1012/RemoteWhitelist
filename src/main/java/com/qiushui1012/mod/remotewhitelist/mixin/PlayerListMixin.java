package com.qiushui1012.mod.remotewhitelist.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.qiushui1012.mod.remotewhitelist.RemoteWhitelist;
import net.minecraft.server.players.PlayerList;

/**
 * 让远程白名单像原版白名单一样把关登录。
 *
 * <p>远程白名单与原版白名单按“或”求值：远程白名单为空时，原版行为完全不被改动；
 * 非空时，玩家只要在<em>任意</em>一个名单上即可通过。原版白名单被禁用时本模组也
 * 不干预。</p>
 */
@Mixin(PlayerList.class)
public abstract class PlayerListMixin {

    @Shadow
    public abstract boolean isUsingWhitelist();

    @Inject(method = "isWhiteListed", at = @At("HEAD"), cancellable = true)
    //#if MC >= 26_01_02
    //$$ private void remotewhitelist$allowRemoteWhitelisted(
    //$$     net.minecraft.server.players.NameAndId player, CallbackInfoReturnable<Boolean> cir) {
    //#else
    private void remotewhitelist$allowRemoteWhitelisted(
        com.mojang.authlib.GameProfile player, CallbackInfoReturnable<Boolean> cir) {
    //#endif
        //#if MC >= 26_01_02
        //$$ if (this.isUsingWhitelist() && RemoteWhitelist.isRemoteWhitelisted(player.id())) {
        //$$     cir.setReturnValue(true);
        //$$ }
        //#else
        if (this.isUsingWhitelist() && RemoteWhitelist.isRemoteWhitelisted(player.getId())) {
            cir.setReturnValue(true);
        }
        //#endif
    }
}
