package dev.ice.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Cosmetics: the player preview in the inventory (also used by other screens with a player model) shows the
 * custom model mob too. The inventory turns the player towards the mouse before this: the model copies that.
 */
@Mixin(InventoryScreen.class)
public abstract class MixinInventoryScreen {

    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/LivingEntity;)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"), cancellable = true, require = 0)
    private static void ice$cosmeticModel(LivingEntity entity, CallbackInfoReturnable<EntityRenderState> cir) {
        try {
            LivingEntity model = dev.ice.features.CosmeticModels.modelFor(entity);
            if (model == null) return;
            EntityRenderState state = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(model).createRenderState(model, 1.0F);
            state.shadowPieces.clear();
            state.outlineColor = 0;
            state.nameTag = null;
            cir.setReturnValue(state);
        } catch (Throwable error) {
            try {
                dev.ice.features.CosmeticModels.onError(entity, error);
            } catch (Throwable ignored) {
            }
        }
    }
}
