package com.qiushui1012.mod.remotewhitelist.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.qiushui1012.mod.remotewhitelist.RemoteWhitelist;
import net.minecraft.server.players.PlayerList;

/**
 * Lets the remote whitelist gate logins exactly like the vanilla whitelist does.
 *
 * <p>The remote whitelist and the vanilla one are evaluated as an OR: when the remote
 * whitelist is empty the vanilla behaviour is left fully untouched; when it is
 * non-empty a player passes if he is on <em>either</em> list. When the vanilla
 * whitelist is disabled the mod does not interfere either.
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
        //$$ if (isUsingWhitelist() && RemoteWhitelist.isRemoteWhitelisted(player.id())) {
        //$$     cir.setReturnValue(true);
        //$$ }
        //#else
        if (isUsingWhitelist() && RemoteWhitelist.isRemoteWhitelisted(player.getId())) {
            cir.setReturnValue(true);
        }
        //#endif
    }
}
