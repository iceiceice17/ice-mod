package dev.ice.mixin;

import dev.ice.features.ExperimentsSolver;
import dev.ice.features.ToolkitCropReplacer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Same hook as SkyHanni's MixinSimpleContainer (ReplaceItemEvent): lets the Superpairs solver show an
 * uncovered card as its real item (icon and tooltip), and the Farming Toolkit show crops instead of tools.
 * Client-side display only.
 */
@Mixin(SimpleContainer.class)
public abstract class MixinSimpleContainer {

    @Inject(method = "getItem", at = @At("RETURN"), cancellable = true)
    private void ice$replaceItem(int slot, CallbackInfoReturnable<ItemStack> cir) {
        try {
            ItemStack original = cir.getReturnValue();
            ItemStack replaced = ExperimentsSolver.replaceItem(original, slot);
            replaced = ToolkitCropReplacer.replaceItem(replaced, slot);
            if (replaced != original) cir.setReturnValue(replaced);
        } catch (Throwable ignored) {
        }
    }
}
