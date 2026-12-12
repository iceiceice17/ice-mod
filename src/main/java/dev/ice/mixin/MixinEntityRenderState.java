package dev.ice.mixin;

import dev.ice.render.CosmeticState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** Cosmetics: the model mob's render state drawn instead of this (player) state. */
@Mixin(EntityRenderState.class)
public abstract class MixinEntityRenderState implements CosmeticState {
    @Unique
    private EntityRenderState ice$replacement;

    @Override
    public EntityRenderState ice$getReplacement() {
        return ice$replacement;
    }

    @Override
    public void ice$setReplacement(EntityRenderState state) {
        ice$replacement = state;
    }
}
