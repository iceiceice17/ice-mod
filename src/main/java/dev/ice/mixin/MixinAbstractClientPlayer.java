package dev.ice.mixin;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Profile viewer: the player model in /pv gets the viewed player's skin. */
@Mixin(AbstractClientPlayer.class)
public abstract class MixinAbstractClientPlayer {

    @Inject(method = "getSkin", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$pvSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        PlayerSkin skin = dev.ice.gui.PvScreen.skinFor((AbstractClientPlayer) (Object) this);
        if (skin != null) cir.setReturnValue(skin);
    }
}
