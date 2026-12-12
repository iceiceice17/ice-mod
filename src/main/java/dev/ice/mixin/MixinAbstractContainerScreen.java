package dev.ice.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory: Item Rarity, Inventory Search and Highlight Active Pet behind each slot's item. */
@Mixin(AbstractContainerScreen.class)
public abstract class MixinAbstractContainerScreen {

    @Inject(method = "extractSlot", at = @At("HEAD"), require = 0)
    private void ice$slotTint(GuiGraphicsExtractor graphics, Slot slot, int mouseX, int mouseY, CallbackInfo ci) {
        try {
            dev.ice.features.ItemRarityHighlight.INSTANCE.drawSlot(graphics, slot);
            dev.ice.features.InventorySearch.INSTANCE.drawSlot(graphics, slot);
            dev.ice.features.ActivePetHighlight.INSTANCE.drawOverlay(graphics, slot);
        } catch (Throwable ignored) {
        }
    }
}
