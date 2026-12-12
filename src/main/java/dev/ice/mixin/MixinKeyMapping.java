package dev.ice.mixin;

import dev.ice.features.GardenKeybinds;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Garden Keybinds (SkyHanni MixinKeyMapping + GardenCustomKeybinds): farming keys replace the Minecraft ones. */
@Mixin(KeyMapping.class)
public abstract class MixinKeyMapping {

    @Inject(method = "isDown", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$isDown(CallbackInfoReturnable<Boolean> cir) {
        Boolean value = GardenKeybinds.isDown((KeyMapping) (Object) this);
        if (value != null) cir.setReturnValue(value);
    }

    @Inject(method = "consumeClick", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$consumeClick(CallbackInfoReturnable<Boolean> cir) {
        Boolean value = GardenKeybinds.consumeClick((KeyMapping) (Object) this);
        if (value != null) cir.setReturnValue(value);
    }
}
