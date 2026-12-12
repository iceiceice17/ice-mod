package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import net.fabricmc.fabric.api.event.player.AttackBlockCallback
import net.minecraft.world.InteractionResult

/**
 * Mutes the sounds of breaking crops - ONLY in the Garden and ONLY while you break crops:
 * the crop's break sound and the XP orb "ding" Hypixel plays for every broken crop.
 *
 * When you start breaking a block (Fabric AttackBlockCallback, fired before the block is removed),
 * we look at what block it is. If it is a crop, its position is remembered for a moment, and the
 * "block.*.break" sound played at that position is cancelled in MixinSoundEngine.
 * Other sounds (and breaking non-crop blocks) are never touched. Nothing is sent to the server.
 */
object CropBreakMute {
    /** Vanilla blocks Hypixel uses for Garden crops (description id "block.minecraft.<id>"). */
    private val cropIds = setOf(
        "wheat", "carrots", "potatoes", "beetroots", "nether_wart",
        "sugar_cane", "cactus", "melon", "pumpkin", "cocoa",
        "red_mushroom", "brown_mushroom",
        "sunflower", "rose_bush", "blue_orchid", "poppy", "dandelion", "wildflowers",
    )

    private const val KEEP_MS = 1000L

    private class Broken(val x: Double, val y: Double, val z: Double, val time: Long)

    private val recent = ArrayDeque<Broken>()

    /** Last time you broke a crop in the Garden (XP "ding" mute, "currently farming" for trackers). */
    @Volatile
    var lastCropBreak = 0L
        private set

    fun register() {
        AttackBlockCallback.EVENT.register { _, level, _, pos, _ ->
            try {
                if (SkyBlockData.inGarden) {
                    val id = level.getBlockState(pos).block.descriptionId.substringAfterLast('.')
                    if (id in cropIds) {
                        val now = System.currentTimeMillis()
                        lastCropBreak = now
                        if (Config.farming.muteCropBreak.enabled) {
                            recent.addLast(Broken(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5, now))
                            while (recent.size > 64 || recent.firstOrNull()?.let { now - it.time > KEEP_MS } == true) recent.removeFirst()
                        }
                    }
                }
            } catch (_: Throwable) {
            }
            InteractionResult.PASS
        }
    }

    /** Called from MixinSoundEngine. */
    @JvmStatic
    fun shouldMuteSound(soundPath: String, x: Double, y: Double, z: Double): Boolean {
        if (!Config.farming.muteCropBreak.enabled || !SkyBlockData.inGarden) return false
        val now = System.currentTimeMillis()

        // Hypixel plays the XP orb pickup "ding" at you on every crop you break.
        // Muted only right after you broke a crop (so it is not muted otherwise).
        if (soundPath == "entity.experience_orb.pickup") {
            if (now - lastCropBreak > 1000) return false
            val player = mc.player ?: return false
            val dx = player.x - x
            val dy = player.y - y
            val dz = player.z - z
            return dx * dx + dy * dy + dz * dz <= 4.0 * 4.0
        }

        if (!soundPath.startsWith("block.") || !soundPath.endsWith(".break")) return false
        // Tall crops (sugar cane, cactus, sunflower, rose bush) also break the blocks above
        return recent.any { b ->
            now - b.time <= KEEP_MS &&
                Math.abs(b.x - x) <= 0.6 && Math.abs(b.z - z) <= 0.6 && Math.abs(b.y - y) <= 3.1
        }
    }
}
