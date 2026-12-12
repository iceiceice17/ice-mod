package dev.ice.mixin;

import net.minecraft.world.entity.WalkAnimationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Cosmetics: copies the player's walk animation onto the model mob. */
@Mixin(WalkAnimationState.class)
public interface WalkAnimationAccessor {
    @Accessor("speedOld")
    float ice$getSpeedOld();

    @Accessor("speedOld")
    void ice$setSpeedOld(float value);

    @Accessor("speed")
    float ice$getSpeed();

    @Accessor("speed")
    void ice$setSpeed(float value);

    @Accessor("position")
    float ice$getPosition();

    @Accessor("position")
    void ice$setPosition(float value);
}
