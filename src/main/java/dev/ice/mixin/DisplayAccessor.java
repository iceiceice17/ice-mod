package dev.ice.mixin;

import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Mob Finder -> Duplico: Duplicos are item displays with a position interpolation of 3 ticks (like Skyblocker). */
@Mixin(Display.class)
public interface DisplayAccessor {
    @Invoker("getPosRotInterpolationDuration")
    int ice$getPosRotInterpolationDuration();
}
