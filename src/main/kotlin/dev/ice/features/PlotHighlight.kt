package dev.ice.features

import dev.ice.Ice
import dev.ice.config.Config
import dev.ice.config.WhenToShow
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import net.minecraft.world.phys.AABB

/**
 * Highlights Garden plots that have pests, like PestFinder.onRenderWorld + GardenPlotApi.renderPlot in SkyHanni:
 * a grid on the plot walls (every 4 blocks, heights 66..102), corners thicker.
 * Plot you stand in: red lines / dark red corners; other plots: gold lines / red corners.
 * Drawn with depth testing (hidden behind blocks).
 */
object PlotHighlight {
    private const val PLOT_SIZE = 96
    private const val MIN_Y = 66.0
    private const val MAX_Y = 66.0 + 36

    private val gold = 0xCCFFAA00.toInt()
    private val red = 0xCCFF5555.toInt()
    private val darkRed = 0xCCAA0000.toInt()

    /** Line segments to draw this frame: box + color. */
    fun lines(): List<Pair<AABB, Int>> {
        val config = Config.farming.pestDisplay
        if (!SkyBlockData.inOwnGarden || !config.enabled || !config.highlightPlots) return emptyList()
        if (!shouldShowBasedOnHeldItem(config.whenToShow)) return emptyList()

        val infested = PestTracker.getInfestedPlots()
        if (infested.isEmpty()) return emptyList()

        val current = PestTracker.currentPlot()
        // Rebuilt 10 times a second (hundreds of line boxes per plot), not every frame
        val now = System.currentTimeMillis()
        val key = infested.joinToString(",") { it.id.toString() } + "|" + current?.id
        if (key == cacheKey && now - cacheTime < 100) return cache
        val result = ArrayList<Pair<AABB, Int>>()
        for (plot in infested) {
            val minX = plot.minX
            val minZ = plot.minZ
            // PestFinder: plot you stand in — red/dark red, others — gold/red
            val inside = plot === current
            addPlotGrid(result, minX, minZ, if (inside) red else gold, if (inside) darkRed else red)
        }
        cache = result
        cacheKey = key
        cacheTime = now
        return result
    }

    private var cache: List<Pair<AABB, Int>> = emptyList()
    private var cacheKey = ""
    private var cacheTime = 0L

    private var px = 0.0
    private var py = 0.0
    private var pz = 0.0

    /**
     * Half-thickness of a line segment, growing with distance so lines stay ~2 px wide far away
     * (SkyHanni draws real 2 px lines; we draw thin boxes).
     */
    private fun half(x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double, corner: Boolean): Double {
        val cx = px.coerceIn(minOf(x0, x1), maxOf(x0, x1))
        val cy = py.coerceIn(minOf(y0, y1), maxOf(y0, y1))
        val cz = pz.coerceIn(minOf(z0, z1), maxOf(z0, z1))
        val d = Math.sqrt((cx - px) * (cx - px) + (cy - py) * (cy - py) + (cz - pz) * (cz - pz))
        val base = (d * 0.0011).coerceIn(0.015, 0.3)
        return if (corner) base * 1.6 else base
    }

    private fun seg(
        out: MutableList<Pair<AABB, Int>>, x0: Double, y0: Double, z0: Double, x1: Double, y1: Double, z1: Double,
        color: Int, corner: Boolean = false,
    ) {
        if (minOf(x0, x1) < -240.01 || maxOf(x0, x1) > 240.01 || minOf(z0, z1) < -240.01 || maxOf(z0, z1) > 240.01) return
        val t = half(x0, y0, z0, x1, y1, z1, corner)
        out += AABB(minOf(x0, x1) - t, minOf(y0, y1) - t, minOf(z0, z1) - t, maxOf(x0, x1) + t, maxOf(y0, y1) + t, maxOf(z0, z1) + t) to color
    }

    /** GardenPlotApi.renderPlot */
    private fun addPlotGrid(out: MutableList<Pair<AABB, Int>>, minX: Double, minZ: Double, line: Int, corner: Int) {
        val player = Ice.mc.player ?: return
        px = player.x; py = player.eyeY; pz = player.z
        val size = PLOT_SIZE.toDouble()
        // 4 vertical corners
        for (dx in listOf(0.0, size)) for (dz in listOf(0.0, size)) {
            seg(out, minX + dx, MIN_Y, minZ + dz, minX + dx, MAX_Y, minZ + dz, corner, corner = true)
        }
        // Vertical lines every 4 blocks on all four walls
        var i = 4
        while (i < PLOT_SIZE) {
            seg(out, minX + i, MIN_Y, minZ, minX + i, MAX_Y, minZ, line)
            seg(out, minX + i, MIN_Y, minZ + size, minX + i, MAX_Y, minZ + size, line)
            seg(out, minX, MIN_Y, minZ + i, minX, MAX_Y, minZ + i, line)
            seg(out, minX + size, MIN_Y, minZ + i, minX + size, MAX_Y, minZ + i, line)
            i += 4
        }
        // Horizontal rings every 4 blocks
        var y = MIN_Y
        while (y <= MAX_Y) {
            seg(out, minX, y, minZ, minX + size, y, minZ, line)
            seg(out, minX, y, minZ + size, minX + size, y, minZ + size, line)
            seg(out, minX, y, minZ, minX, y, minZ + size, line)
            seg(out, minX + size, y, minZ, minX + size, y, minZ + size, line)
            y += 4
        }
    }

    private fun shouldShowBasedOnHeldItem(whenToShow: WhenToShow): Boolean = when (whenToShow) {
        WhenToShow.ALWAYS -> true
        WhenToShow.VACUUM -> Garden.hasVacuumInHand()
        WhenToShow.LASSO -> Garden.hasLassoInHand()
        WhenToShow.VACUUM_OR_LASSO -> Garden.hasVacuumInHand() || Garden.hasLassoInHand()
    }
}
