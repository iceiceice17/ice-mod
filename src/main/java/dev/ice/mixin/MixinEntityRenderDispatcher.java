package dev.ice.mixin;

import dev.ice.features.SlayerHighlight;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/**
 * Same hook as SkyHanni's MixinEntityRenderDispatcher.shouldRender (26.3 signature):
 * entities in SlayerHighlight.hiddenEntities (dead T5 Sven wolves and their nametags) are not rendered.
 * Client-side display only.
 */
@Mixin(EntityRenderDispatcher.class)
public abstract class MixinEntityRenderDispatcher {

    @Inject(method = "shouldRender", at = @At("HEAD"), cancellable = true)
    private void ice$hideEntity(Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTick, CallbackInfoReturnable<Boolean> cir) {
        try {
            if (SlayerHighlight.shouldHide(entity) || dev.ice.features.SeaCreatureFeatures.shouldHidePlayer(entity) || dev.ice.features.BaitDisplay.shouldHideBobber(entity)) cir.setReturnValue(false);
        } catch (Throwable ignored) {
        }
    }

    private static boolean ice$inCosmetic = false;

    /**
     * Cosmetics: a player with a custom model - besides the player's own render state (kept: the game expects an
     * AvatarRenderState for the local player) the state of a client-only copy of the mob placed on the player is
     * extracted (see CosmeticModels) and attached to it; submit draws the mob instead. The name tag (with nick /
     * color) and the glow outline come from the player.
     */
    @Inject(method = "extractEntity", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$cosmeticModel(Entity entity, float partialTick, CallbackInfoReturnable<EntityRenderState> cir) {
        if (ice$inCosmetic) return;
        try {
            LivingEntity model = dev.ice.features.CosmeticModels.modelFor(entity);
            if (model == null) return;
            EntityRenderDispatcher self = (EntityRenderDispatcher) (Object) this;
            ice$inCosmetic = true;
            EntityRenderState player;
            EntityRenderState state;
            try {
                player = self.extractEntity(entity, partialTick);
                state = self.extractEntity(model, partialTick);
            } finally {
                ice$inCosmetic = false;
            }
            state.nameTag = player.nameTag;
            state.outlineColor = player.outlineColor;
            if (state.nameTag != null) {
                Vec3 attachment = dev.ice.features.CosmeticModels.nameTagAttachment(model, partialTick);
                state.nameTagAttachment = attachment != null ? attachment : player.nameTagAttachment;
            }
            ((dev.ice.render.CosmeticState) player).ice$setReplacement(state);
            cir.setReturnValue(player);
        } catch (Throwable error) {
            ice$inCosmetic = false;
            try {
                dev.ice.features.CosmeticModels.onError(entity, error);
            } catch (Throwable ignored) {
            }
        }
    }

    /** Cosmetics: draws the model mob in place of the player (same position, so the same offsets). */
    @Inject(method = "submit", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$submitModel(EntityRenderState state, net.minecraft.client.renderer.state.level.CameraRenderState camera, double x, double y, double z, com.mojang.blaze3d.vertex.PoseStack pose, net.minecraft.client.renderer.SubmitNodeCollector collector, org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        EntityRenderState replacement = ((dev.ice.render.CosmeticState) state).ice$getReplacement();
        if (replacement == null) return;
        try {
            ((EntityRenderDispatcher) (Object) this).submit(replacement, camera, x, y, z, pose, collector);
            ci.cancel();
        } catch (Throwable ignored) {
            // the player is drawn normally
        }
    }
}
