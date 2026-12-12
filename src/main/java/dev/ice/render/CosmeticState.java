package dev.ice.render;

import net.minecraft.client.renderer.entity.state.EntityRenderState;

/**
 * Cosmetics: a player's render state carrying the render state of its model mob. The player state itself is kept
 * (the game expects an AvatarRenderState for the local player); at submit the model is drawn in its place.
 */
public interface CosmeticState {
    EntityRenderState ice$getReplacement();

    void ice$setReplacement(EntityRenderState state);
}
