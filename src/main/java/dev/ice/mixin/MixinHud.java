package dev.ice.mixin;

import net.minecraft.client.gui.Hud;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Action bar text (both the action bar packet and overlay system chat end here): Metal Detector Solver. */
@Mixin(Hud.class)
public class MixinHud {
    @Inject(method = "setOverlayMessage", at = @At("HEAD"), require = 0)
    private void ice$actionBar(Component message, boolean animate, CallbackInfo ci) {
        try {
            dev.ice.features.MetalDetectorSolver.onActionBar(message.getString());
        } catch (Throwable ignored) {
        }
    }

    /** Inventory -> Item Rarity on the hotbar. */
    @Inject(method = "extractSlot", at = @At("HEAD"), require = 0)
    private void ice$hotbarRarity(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int x, int y, net.minecraft.client.DeltaTracker deltaTracker, net.minecraft.world.entity.player.Player player, net.minecraft.world.item.ItemStack itemStack, int seed, CallbackInfo ci) {
        try {
            dev.ice.features.ItemRarityHighlight.INSTANCE.drawHotbar(graphics, itemStack, x, y);
        } catch (Throwable ignored) {
        }
    }
}
