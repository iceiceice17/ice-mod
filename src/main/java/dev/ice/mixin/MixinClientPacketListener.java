package dev.ice.mixin;

import dev.ice.features.ServerTps;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Chat commands (like Odin's ServerUtils):
 *  - !tps: the server sends its time every 20 ticks;
 * Floor Drop highlight: particle packets (the green sparkles of a floor drop).
 */
@Mixin(ClientPacketListener.class)
public abstract class MixinClientPacketListener {

    /** Dungeon Titles: the F7 terminal progress comes as a subtitle ("qt5n activated a terminal! (1/7)"). */
    @Inject(method = "setSubtitleText", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$onSubtitle(net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket packet, CallbackInfo ci) {
        try {
            // The handler runs first on the network thread, then again on the game thread: only the latter
            if (!net.minecraft.client.Minecraft.getInstance().isSameThread()) return;
            String text = packet.text().getString();
            dev.ice.features.DungeonTitles.onSubtitle(text);
            // Dungeon QoL -> Terminal message hider
            if (dev.ice.features.DungeonQoL.shouldHideTitle(text) || dev.ice.features.SlayerQoL.shouldHideDaggerTitle(text)) ci.cancel();
        } catch (Throwable ignored) {
        }
    }

    /** Dungeon QoL -> Terminal message hider: the same text as a title. */
    @Inject(method = "setTitleText", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$onTitle(net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket packet, CallbackInfo ci) {
        try {
            if (!net.minecraft.client.Minecraft.getInstance().isSameThread()) return;
            String text = packet.text().getString();
            dev.ice.features.DungeonTitles.onSubtitle(text);
            if (dev.ice.features.DungeonQoL.shouldHideTitle(text) || dev.ice.features.SlayerQoL.shouldHideDaggerTitle(text)) ci.cancel();
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "handleSetTime", at = @At("HEAD"), require = 0)
    private void ice$onSetTime(ClientboundSetTimePacket packet, CallbackInfo ci) {
        try {
            ServerTps.onTimePacket();
        } catch (Throwable ignored) {
        }
    }

    @Inject(method = "handleParticleEvent", at = @At("HEAD"), cancellable = true, require = 0)
    private void ice$onParticles(ClientboundLevelParticlesPacket packet, CallbackInfo ci) {
        try {
            // The packet reaches this method on the network thread first, then on the game thread: once
            if (!net.minecraft.client.Minecraft.getInstance().isSameThread()) return;
            dev.ice.features.FloorDropHighlight.onParticle(packet);
            dev.ice.features.CustomHighlight.onParticle(packet);
            // Structure Finder: the Wishing Compass line
            if (packet.particle().getType() == net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER)
                dev.ice.features.StructureFinder.onParticle(packet.x(), packet.y(), packet.z());
            // Fishing QoL -> Hide hotspot particles: read for the radius first, then not shown
            if (dev.ice.features.Hotspots.onParticle(packet)) ci.cancel();
        } catch (Throwable ignored) {
        }
    }

    /** Beacon Solver: the note block sounds of the reference beacon (pitch). */
    @Inject(method = "handleSoundEvent", at = @At("HEAD"), require = 0)
    private void ice$onSound(net.minecraft.network.protocol.game.ClientboundSoundPacket packet, CallbackInfo ci) {
        try {
            if (!net.minecraft.client.Minecraft.getInstance().isSameThread()) return;
            String path = packet.getSound().value().location().getPath();
            dev.ice.features.BeaconSolver.onSound(path, packet.getPitch());
        } catch (Throwable ignored) {
        }
    }
}
