package dev.ice.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Structure Finder: right click with the Wishing Compass (only read, nothing changed). */
@Mixin(Minecraft.class)
public abstract class MixinMinecraftUse {
    @Inject(method = "startUseItem", at = @At("HEAD"), require = 0)
    private void ice$onUseItem(CallbackInfo ci) {
        try {
            dev.ice.features.StructureFinder.onUseItem();
        } catch (Throwable ignored) {
        }
    }
}
