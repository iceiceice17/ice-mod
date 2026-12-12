package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.render.Tracer
import dev.ice.utils.Sounds
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks

/**
 * Mining -> Metal Detector Solver (SkyHanni MetalDetectorSolver, from Coleweight / SoopyV2): in the Mines of Divan
 * the Metal Detector's action bar says how far the treasure chest (with the Keepers' parts) is: "TREASURE: 12.3m".
 * The chests can only be at 39 known spots around the middle of the Mines (found by the barrier blocks over the
 * Jade crystal's quartz stairs): the spots at exactly that distance from you are shown as a waypoint (beam + label)
 * with a tracer. Stand still in another place when there are several. Gone when you find it or get within 5 blocks.
 */
object MetalDetectorSolver : Listener {
    private val enabled get() = Config.mining.metalDetector

    /** Chest spots relative to the base (SkyHanni repo MetalDetectorChests): chest = base - offset. */
    private val OFFSETS: List<IntArray> = listOf(
        "-7:38:-2", "-15:38:31", "-17:38:19", "47:37:33", "36:38:45", "48:39:45", "45:39:-13", "-38:38:21",
        "42:38:27", "29:39:-7", "22:38:-15", "-7:39:-26", "-2:38:-6", "43:39:-21", "10:38:-11", "17:38:49",
        "19:38:-17", "-35:39:35", "25:39:5", "-37:36:46", "-24:38:49", "-7:38:48", "-14:39:-24", "-18:39:44",
        "-1:38:-23", "41:37:-37", "19:38:-38", "-7:39:27", "42:38:19", "-33:39:31", "6:39:25", "-2:38:-17",
        "-15:39:5", "-20:39:-12", "-25:38:30", "28:39:-35", "-19:39:-22", "4:38:-15", "36:38:17",
    ).map { s -> s.split(':').map { it.toInt() }.toIntArray() }

    private val distance = Regex("TREASURE: ([\\d.]+)m")
    private val found = Regex("^You found .+ with your Metal Detector!$")

    /** Where the chest can be (block positions). */
    @Volatile
    var predicted: List<BlockPos> = emptyList()
        private set

    @Volatile
    var tracers: List<Tracer> = emptyList()
        private set

    private var base: BlockPos? = null
    private var lastBaseSearch = 0L
    private var ignore: BlockPos? = null
    private var lastFound: BlockPos? = null

    private fun inDivan() = SkyBlockData.stableIsland.equals("Crystal Hollows", ignoreCase = true) &&
        SkyBlockData.scoreboardLines.any { it.contains("Mines of Divan") }

    /** Action bar text (from Ice's GAME messages with overlay). */
    @JvmStatic
    fun onActionBar(raw: String) {
        if (!enabled || predicted.size == 1) return
        val text = SkyBlockData.stripColor(raw)
        val dist = distance.find(text)?.groupValues?.get(1)?.toDoubleOrNull() ?: return
        if (!inDivan()) return
        val player = mc.player ?: return
        if (base == null) findBase()
        val b = base ?: return
        val list = ArrayList<BlockPos>()
        for (o in OFFSETS) {
            val pos = BlockPos(b.x - o[0], b.y - o[1], b.z - o[2])
            if (pos == ignore) continue
            val dx = pos.x - player.x
            val dy = pos.y + 1 - player.y
            val dz = pos.z - player.z
            val d = Math.round(Math.sqrt(dx * dx + dy * dy + dz * dz) * 10) / 10.0
            if (d == dist) list += pos
        }
        update(list)
        // No chat messages (they spammed): a sound once when a new chest spot is found
        val one = list.singleOrNull()
        if (one != null && one != lastFound) {
            lastFound = one
            Sounds.playWarning(dev.ice.utils.Sounds.Alert.METAL_DETECTOR)
        }
    }

    private fun update(list: List<BlockPos>) {
        predicted = list
        tracers = list.map { p ->
            Tracer(point = { doubleArrayOf(p.x + 0.5, p.y + 0.5, p.z + 0.5) }, color = { 0xFFFFAA00.toInt() }, width = { 1.0 })
        }
    }

    /** The barrier blocks 13 over the Jade crystal's quartz stairs: their highest x, y, z corner is the base. */
    private fun findBase() {
        val now = System.currentTimeMillis()
        if (now - lastBaseSearch < 15_000) return
        lastBaseSearch = now
        val level = mc.level ?: return
        val p = mc.player?.blockPosition() ?: return
        val pos = BlockPos.MutableBlockPos()
        val above = BlockPos.MutableBlockPos()
        for (i in -50 until 50) for (j in 30 downTo -30) for (k in -50 until 50) {
            pos.set(p.x + i, p.y + j, p.z + k)
            if (level.getBlockState(pos).block != Blocks.QUARTZ_STAIRS) continue
            above.set(pos.x, pos.y + 13, pos.z)
            if (level.getBlockState(above).block != Blocks.BARRIER) continue
            var cur: BlockPos = above.immutable()
            var changed = true
            while (changed) {
                changed = false
                for (next in listOf(cur.east(), cur.above(), cur.south())) {
                    if (level.getBlockState(next).block == Blocks.BARRIER) {
                        cur = next
                        changed = true
                    }
                }
            }
            base = cur
            return
        }
    }

    override fun onChat(message: String) {
        if (!enabled) return
        if (found.matches(message.trim())) {
            update(emptyList())
        }
    }

    override fun onTick(ticks: Int) {
        if (!enabled || !inDivan()) {
            if (predicted.isNotEmpty()) update(emptyList())
            return
        }
        val player = mc.player ?: return
        val one = predicted.singleOrNull()
        if (one != null) {
            if (player.distanceToSqr(one.x + 0.5, one.y + 0.5, one.z + 0.5) <= 25) {
                ignore = one
                update(emptyList())
                }
        } else if (predicted.isEmpty()) {
            ignore?.let { if (player.distanceToSqr(it.x + 0.5, it.y + 0.5, it.z + 0.5) > 100) ignore = null }
        }
    }

    override fun onWorldChange() {
        base = null
        lastBaseSearch = 0L
        ignore = null
        lastFound = null
        update(emptyList())
    }
}
