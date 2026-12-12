package dev.ice.mixin;

import net.minecraft.client.renderer.block.BlockStateModelSet;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Kuudra -> Theme: draws a block with another block's model (KuudraTheme), like a resource pack. */
@Mixin(BlockStateModelSet.class)
public abstract class MixinBlockStateModelSet {
    @Inject(method = "get", at = @At("HEAD"), cancellable = true)
    private void ice$theme(BlockState state, CallbackInfoReturnable<BlockStateModel> cir) {
        BlockState to = dev.ice.features.KuudraTheme.remap(state);
        if (to != null) cir.setReturnValue(((BlockStateModelSet) (Object) this).get(to));
    }
}
