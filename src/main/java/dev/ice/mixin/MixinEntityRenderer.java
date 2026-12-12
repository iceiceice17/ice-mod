package dev.ice.mixin;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Misc -> Hide nametags through walls: a mob's name tag is dropped while a block is between it and the camera. */
@Mixin(EntityRenderer.class)
public abstract class MixinEntityRenderer {
    @Inject(method = "extractRenderState", at = @At("TAIL"), require = 0)
    private void ice$hideNametag(Entity entity, EntityRenderState state, float tickProgress, CallbackInfo ci) {
        ice$hide(entity, state);
    }

    @Inject(method = "extractNameTags(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;FDD)V", at = @At("TAIL"), require = 0)
    private void ice$hideNametags(Entity entity, EntityRenderState state, float tickProgress, double yOffset, double scale, CallbackInfo ci) {
        ice$hide(entity, state);
    }

    private static void ice$hide(Entity entity, EntityRenderState state) {
        try {
            if ((state.nameTag != null || state.scoreText != null) && dev.ice.features.NametagOcclusion.shouldHide(entity)) {
                state.nameTag = null;
                state.scoreText = null;
            }
        } catch (Throwable ignored) {
        }
    }
}
