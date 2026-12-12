package dev.ice.mixin;

import dev.ice.features.CropBreakMute;
import dev.ice.features.MineshaftCorpseAnnounce;
import dev.ice.features.SlayerHighlight;
import dev.ice.utils.SoundDebug;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Hooks SoundEngine.play (same target as Fabric API 26.3 and SkyHanni's MixinSoundEngine):
 *  - mutes ghast sounds coming from a slayer boss, crop breaking, Organ Donor pings;
 *  - feeds /ice sounds debug logging.
 */
@Mixin(SoundEngine.class)
public abstract class MixinSoundEngine {

    @Inject(
        method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;",
        at = @At("HEAD"),
        cancellable = true
    )
    private void ice$onPlay(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
        try {
            String path = sound.getIdentifier().getPath();
            double x = sound.getX();
            double y = sound.getY();
            double z = sound.getZ();
            boolean mute = SlayerHighlight.shouldMuteSound(path, x, y, z) || CropBreakMute.shouldMuteSound(path, x, y, z)
                || MineshaftCorpseAnnounce.shouldMuteSound(path) || dev.ice.features.DungeonQoL.shouldMuteSound(path);
            if (SoundDebug.isActive()) {
                // At HEAD the sound is not resolved yet: getVolume()/getPitch() can throw (music, etc.)
                float volume = -1f, pitch = -1f;
                try { volume = sound.getVolume(); pitch = sound.getPitch(); } catch (Throwable ignored) {}
                SoundDebug.onSound(path, x, y, z, volume, pitch, mute);
            }
            if (mute) {
                cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
            }
        } catch (Throwable ignored) {
            // never crash the game from a sound hook
        }
    }
}
