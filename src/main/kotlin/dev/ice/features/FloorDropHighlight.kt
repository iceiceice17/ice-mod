package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HitboxSetting
import dev.ice.data.SkyBlockData
import net.fabricmc.fabric.api.event.player.AttackBlockCallback
import net.fabricmc.fabric.api.event.player.UseBlockCallback
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.Display
import net.minecraft.world.item.Items
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Safari / Hunting -> Floor Drop highlight (port of Skyblocker's hunting FloorDrops):
 *  - a green sparkle (happy villager particle) above a block that holds 3 item displays with string is a floor drop;
 *  - that block gets a box (depth tested, visual only) with the setting's color / style;
 *  - a new sparkle over a known drop keeps it; it's also checked again every 2 s (1 string display is enough to
 *    keep it) and goes 5 s after the last confirmation; hitting or clicking the block removes it at once;
 *  - the sparkle can be up to 2 blocks above the drop, and the displays a bit outside the block: both are looked for.
 * Safari setting: only in the Safari; Hunting setting: only on Galatea (Moonglade Marsh) or in Torrhus Canyon.
 */
object FloorDropHighlight : Listener {
    private class Node(val pos: BlockPos, var lastConfirmed: Long)

    private val nodes = HashMap<BlockPos, Node>()
    /** Blocks checked lately (no entity search on every sparkle). */
    private val checked = HashMap<BlockPos, Long>()
    private var lastCleanup = 0L

    /** Boxes for HitboxRenderer (drawn like the block boxes, with the setting's color / style). */
    @Volatile
    var boxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList()
        private set

    /** The setting that applies where you are (null = none). Island names as Skyblocker's Location. */
    private fun current(): HitboxSetting? {
        val island = SkyBlockData.stableIsland ?: return null
        val safari = Config.data.safari.highlight
        val hunting = Config.data.hunting.highlight
        return when {
            safari.enabled && island.equals("Safari", ignoreCase = true) -> safari
            hunting.enabled && (island.equals("Moonglade Marsh", true) || island.equals("Torrhus Canyon", true)) -> hunting
            else -> null
        }
    }

    fun register() {
        AttackBlockCallback.EVENT.register { _, _, _, pos, _ ->
            if (nodes.remove(pos) != null) rebuild()
            InteractionResult.PASS
        }
        UseBlockCallback.EVENT.register { _, _, _, hit ->
            if (nodes.remove(hit.blockPos) != null) rebuild()
            InteractionResult.PASS
        }
    }

    /** Item displays holding string inside the block at [pos]. */
    private fun stringDisplays(pos: BlockPos): Int {
        val level = mc.level ?: return 0
        val box = AABB.ofSize(Vec3.atCenterOf(pos), 1.3, 1.3, 1.3)
        return level.getEntitiesOfClass(Display.ItemDisplay::class.java, box) { true }.count { display ->
            val stack = runCatching { display.itemRenderState()?.itemStack() }.getOrNull()
            stack != null && !stack.isEmpty && stack.item == Items.STRING
        }
    }

    /** Called from MixinClientPacketListener (game thread) for every particle packet. */
    @JvmStatic
    fun onParticle(packet: ClientboundLevelParticlesPacket) {
        if (packet.particle().type != ParticleTypes.HAPPY_VILLAGER || current() == null) return
        val now = System.currentTimeMillis()
        // The sparkle is above the block that holds the drop: the block under it, or one / two below
        val top = BlockPos.containing(packet.x(), packet.y(), packet.z())
        val candidates = listOf(top.below(), top, top.below(2))
        // A sparkle over a known drop: it's still there
        candidates.firstOrNull { it in nodes }?.let { nodes[it]!!.lastConfirmed = now; return }
        for (pos in candidates) {
            // Sparkles come many per second: a block that wasn't a drop isn't checked again for 1 s
            val last = checked[pos]
            if (last != null && now - last < 1_000) continue
            checked[pos] = now
            // 3 string displays make a drop; 2 while it is still loading
            if (stringDisplays(pos) >= 2) {
                nodes[pos] = Node(pos, now)
                rebuild()
                break
            }
        }
        // Old entries dropped at most once a second (not on every sparkle)
        if (checked.size > 256 && now - lastCleanup > 1_000) {
            lastCleanup = now
            checked.entries.removeIf { now - it.value > 1_000 }
        }
    }

    private fun rebuild() {
        val setting = current()
        boxes = if (setting == null) emptyList() else nodes.keys.map { pos -> AABB(pos) to { setting } }
    }

    override fun onTick(ticks: Int) {
        if (ticks % 20 != 0) return
        if (nodes.isEmpty()) {
            if (boxes.isNotEmpty()) boxes = emptyList()
            return
        }
        if (current() == null) {
            nodes.clear()
            checked.clear()
            boxes = emptyList()
            return
        }
        val now = System.currentTimeMillis()
        val iterator = nodes.values.iterator()
        while (iterator.hasNext()) {
            val node = iterator.next()
            // Checked again 2 s after the last confirmation; gone 5 s without one
            if (now - node.lastConfirmed >= 2_000 && stringDisplays(node.pos) >= 1) node.lastConfirmed = now
            if (now - node.lastConfirmed > 5_000) iterator.remove()
        }
        rebuild()
    }

    override fun onWorldChange() {
        nodes.clear()
        checked.clear()
        boxes = emptyList()
    }
}
