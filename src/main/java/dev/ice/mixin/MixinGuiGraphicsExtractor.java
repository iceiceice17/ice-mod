package dev.ice.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiItemRenderState;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Inventory -> Enchant Book Labels: books collected while items are drawn, labels drawn on top afterwards. */
@Mixin(GuiGraphicsExtractor.class)
public abstract class MixinGuiGraphicsExtractor {

    @ModifyExpressionValue(method = "item(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;III)V", at = @At(value = "NEW", target = "net/minecraft/client/renderer/state/gui/GuiItemRenderState"), require = 0)
    private GuiItemRenderState ice$collectBook(GuiItemRenderState item, @Local(argsOnly = true) ItemStack stack) {
        try {
            dev.ice.features.EnchantBookLabels.collect((GuiGraphicsExtractor) (Object) this, stack, item.x(), item.y(), item.scissorArea());
        } catch (Throwable ignored) {
        }
        return item;
    }

    @Inject(method = "applyCursor", at = @At("HEAD"), require = 0)
    private void ice$drawRemainingBooks(Window window, CallbackInfo ci) {
        try {
            dev.ice.features.EnchantBookLabels.drawCollected((GuiGraphicsExtractor) (Object) this);
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "extractDeferredElements", at = @At("HEAD"), require = 0)
    private void ice$drawBooks(int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
        try {
            dev.ice.features.EnchantBookLabels.drawCollected((GuiGraphicsExtractor) (Object) this);
        } catch (Throwable ignored) {
        }
    }
}
