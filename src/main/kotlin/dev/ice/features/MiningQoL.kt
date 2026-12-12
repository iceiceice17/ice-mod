package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import dev.ice.utils.now
import net.fabricmc.fabric.api.event.player.AttackBlockCallback
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionResult

/**
 * Mining QoL -> "Pity not counting warning": in the Glacite Tunnels, warns when you keep breaking blocks
 * that give Mineshaft pity but the "Glacite Mineshafts: N/2,000" line of the Pity tab widget doesn't change.
 * Pity blocks and their values are the ones Skyblocker's Pickobulus helper uses for the Glacite Tunnels.
 */
object MiningQoL : Listener {
    private val config get() = Config.mining.qol

    /** Block id (descriptionId tail) -> pity per block (Skyblocker PickobulusHelper.handleGlaciteTunnels). */
    private fun pityOf(id: String): Int = when {
        id == "packed_ice" -> 2
        id.endsWith("stained_glass") || id.endsWith("stained_glass_pane") -> 2
        id == "polished_diorite" -> 4
        id == "prismarine" || id == "prismarine_bricks" || id == "dark_prismarine" -> 1
        id == "light_blue_wool" || id == "gray_wool" || id == "cyan_terracotta" -> 1
        id == "brown_terracotta" || id == "terracotta" || id == "smooth_red_sandstone" -> 2
        id == "infested_cobblestone" || id == "clay" -> 2
        else -> 0
    }

    private val pityLine = Regex("Glacite Mineshafts: (?<pity>[\\d,]+)/[\\d,]+")

    /** A pity block you hit: its block id, pity and when. */
    private class Hit(val id: String, val pity: Int, val time: Long)

    /** Pity blocks you hit, counted once the block changes (Hypixel turns mined blocks into bedrock / air). */
    private val hit = LinkedHashMap<BlockPos, Hit>()

    private var lastPity: Int? = null
    /** Pity of the blocks broken since the tab value last changed. */
    private var minedSinceChange = 0
    private var firstMinedSinceChange = 0L
    private var warned = false
    private var warnedNoWidget = false

    /** Glacite Tunnels / Great Glacite Lake (the only places where Mineshafts spawn). */
    private fun inTunnels(): Boolean {
        if (SkyBlockData.currentIsland != "Dwarven Mines") return false
        return SkyBlockData.scoreboardLines.any { it.contains("Glacite Tunnels") || it.contains("Great Glacite Lake") }
    }

    fun register() {
        AttackBlockCallback.EVENT.register { _, level, _, pos, _ ->
            try {
                if (config.pityWarning && inTunnels()) {
                    val id = level.getBlockState(pos).block.descriptionId.substringAfterLast('.')
                    val pity = pityOf(id)
                    if (pity > 0) {
                        hit[pos] = Hit(id, pity, now())
                        while (hit.size > 64) hit.remove(hit.keys.first())
                    }
                }
            } catch (_: Throwable) {
            }
            InteractionResult.PASS
        }
    }

    override fun onWorldChange() {
        hit.clear()
        lastPity = null
        minedSinceChange = 0
        warned = false
    }

    override fun onTick(ticks: Int) {
        if (!config.pityWarning || hit.isEmpty() && minedSinceChange == 0) return
        val level = mc.level ?: return
        val time = now()

        // A hit block that became something else (bedrock while it regenerates, or air) was mined
        val iterator = hit.entries.iterator()
        while (iterator.hasNext()) {
            val (pos, h) = iterator.next()
            val id = runCatching { level.getBlockState(pos).block.descriptionId.substringAfterLast('.') }.getOrNull() ?: continue
            when {
                id != h.id -> {
                    if (minedSinceChange == 0) firstMinedSinceChange = time
                    minedSinceChange += h.pity
                    iterator.remove()
                }
                time - h.time > 10_000 -> iterator.remove()
            }
        }

        if (ticks % 10 != 0) return
        // The "Glacite Mineshafts: N/2,000" line anywhere in the tab list (its widget header isn't a known one)
        val pity = SkyBlockData.tabLines.firstNotNullOfOrNull { pityLine.find(it)?.groups?.get("pity")?.value?.replace(",", "")?.toIntOrNull() }
        if (pity == null) {
            if (minedSinceChange >= 10 && !warnedNoWidget) {
                warnedNoWidget = true
                Chat.send("§cCan't see your Mineshaft pity: enable the Pity widget in /tab (Glacite Mineshafts).")
            }
            return
        }
        if (pity != lastPity) {
            lastPity = pity
            minedSinceChange = 0
            warned = false
            return
        }
        // The tab lags a few seconds behind: warn after 30+ pity worth of blocks and 5 s without a change
        if (!warned && minedSinceChange >= 30 && time - firstMinedSinceChange > 5_000) {
            warned = true
            TitleOverlay.show("§cPity isn't counting!", 2_000)
            Chat.send("§cMineshaft pity isn't counting!")
            Sounds.playWarning(dev.ice.utils.Sounds.Alert.PITY)
        }
    }
}
