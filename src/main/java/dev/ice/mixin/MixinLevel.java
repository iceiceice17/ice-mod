package dev.ice.mixin;

import dev.ice.features.GardenRain;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hide rain in the Garden: the client world reports no rain there, so rain/snow is not rendered,
 * there are no rain sounds or splash particles and the sky is not darkened. Visual only.
 */
@Mixin(Level.class)
public abstract class MixinLevel {

    @Inject(method = "getRainLevel", at = @At("HEAD"), cancellable = true)
    private void ice$hideGardenRain(float partialTick, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ClientLevel && GardenRain.shouldHide()) {
            cir.setReturnValue(0.0f);
        }
    }

    /** Thunder too (Hide Weather): no lightning-dark sky. */
    @Inject(method = "getThunderLevel", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$hideThunder(float partialTick, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof ClientLevel && GardenRain.shouldHide()) {
            cir.setReturnValue(0.0f);
        }
    }
}
