package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HitboxSetting
import dev.ice.config.HitboxStyle
import dev.ice.config.Waypoint
import dev.ice.config.WaypointGroup
import dev.ice.data.SkyBlockData
import dev.ice.render.WaypointBox
import dev.ice.render.Tracer
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import java.util.Locale

/**
 * Ordered Waypoints (port of Wallahi's): groups of waypoints per island. An ordered group shows the current point
 * (white), the next one (green, bigger label, with a line to it) and the previous one (faded red); reaching the next
 * one moves the route on. An unordered group shows all of its points.
 */
object OrderedWaypoints : Listener {
    private const val CURRENT_COLOR = -1
    private const val NEXT_COLOR = 0xCC55FF55.toInt()
    private const val PREVIOUS_COLOR = 0x66FF5555

    class Label(val text: String, val pos: Vec3, val scale: Float, val distance: Boolean = true)

    @Volatile var wallBoxes: List<WaypointBox> = emptyList(); private set
    @Volatile var boxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList(); private set
    @Volatile var tracers: List<Tracer> = emptyList(); private set
    @Volatile var labels: List<Label> = emptyList(); private set

    private val config get() = Config.data.waypoints

    fun normalize(name: String) = name.lowercase(Locale.ROOT).replace('_', ' ').removePrefix("the ").trim()

    fun matchesIsland(groupIsland: String, island: String?): Boolean {
        if (groupIsland.isBlank()) return true
        return island != null && normalize(groupIsland) == normalize(island)
    }

    fun findGroup(name: String): WaypointGroup? = config.groups.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }

    fun createGroup(name: String): WaypointGroup {
        val group = WaypointGroup()
        group.name = name.trim().ifEmpty { "Group ${config.groups.size + 1}" }
        group.island = SkyBlockData.currentIsland ?: ""
        config.groups.add(group)
        Config.save()
        return group
    }

    private fun nextName(group: WaypointGroup): String {
        var index = group.waypoints.size + 1
        while (group.waypoints.any { it.name == index.toString() }) index++
        return index.toString()
    }

    /** A waypoint on the block you stand on. */
    fun addHere(group: WaypointGroup, name: String? = null): Waypoint? {
        val player = mc.player ?: return null
        val pos = player.blockPosition().below()
        val waypoint = Waypoint(pos.x, pos.y, pos.z, name?.trim()?.ifEmpty { null } ?: nextName(group), config.color.argb)
        group.waypoints.add(waypoint)
        Config.save()
        return waypoint
    }

    fun removeWaypoint(group: WaypointGroup, name: String): Boolean {
        val waypoint = group.waypoints.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } ?: return false
        group.waypoints.remove(waypoint)
        if (group.currentIndex >= group.waypoints.size) group.currentIndex = 0
        Config.save()
        return true
    }

    private fun radius() = config.activationRadius.coerceIn(1, 10).toDouble()

    private fun step(group: WaypointGroup, direction: Int): Int? {
        val size = group.waypoints.size
        if (size <= 1) return null
        val from = group.currentIndex.coerceIn(0, size - 1)
        for (offset in 1 until size) {
            val index = ((from + direction * offset) % size + size) % size
            if (group.waypoints[index].enabled) return index
        }
        return null
    }

    fun next(group: WaypointGroup) { step(group, 1)?.let { group.currentIndex = it } }
    fun previous(group: WaypointGroup) { step(group, -1)?.let { group.currentIndex = it } }
    fun reset(group: WaypointGroup) { group.currentIndex = 0 }

    private fun activeGroups(): List<WaypointGroup> {
        val island = SkyBlockData.currentIsland
        return config.groups.filter { it.enabled && it.waypoints.isNotEmpty() && matchesIsland(it.island, island) }
    }

    override fun onTick(ticks: Int) {
        if (!config.enabled) {
            if (wallBoxes.isNotEmpty() || boxes.isNotEmpty() || tracers.isNotEmpty() || labels.isNotEmpty()) clear()
            return
        }
        // 4 times a second is enough to notice reaching a point and to rebuild what is drawn
        if (ticks % 5 != 0) return
        val groups = activeGroups()
        if (groups.isEmpty()) {
            if (wallBoxes.isNotEmpty() || boxes.isNotEmpty() || tracers.isNotEmpty() || labels.isNotEmpty()) clear()
            return
        }
        advance(groups)
        rebuild(groups)
    }

    private fun clear() {
        wallBoxes = emptyList(); boxes = emptyList(); tracers = emptyList(); labels = emptyList()
    }

    override fun onWorldChange() {
        config.groups.forEach { it.currentIndex = 0 }
        clear()
    }

    private fun advance(groups: List<WaypointGroup>) {
        val player = mc.player ?: return
        val r = radius()
        for (group in groups) {
            if (!group.ordered) continue
            if (group.currentIndex !in group.waypoints.indices) group.currentIndex = 0
            if (!group.waypoints[group.currentIndex].enabled) {
                step(group, 1)?.let { group.currentIndex = it }
                continue
            }
            val next = step(group, 1) ?: continue
            val w = group.waypoints[next]
            if (player.distanceToSqr(w.x + 0.5, w.y + 0.5, w.z + 0.5) <= r * r) group.currentIndex = next
        }
    }

    private fun withAlpha(color: Int, factor: Double): Int {
        val alpha = ((color ushr 24 and 0xFF) * factor).toInt().coerceIn(0, 255)
        return color and 0xFFFFFF or (alpha shl 24)
    }

    private fun rebuild(groups: List<WaypointGroup>) {
        val newWallBoxes = ArrayList<WaypointBox>()
        val newBoxes = ArrayList<Pair<AABB, () -> HitboxSetting>>()
        val newTracers = ArrayList<Tracer>()
        val newLabels = ArrayList<Label>()
        val style = config.style

        fun add(w: Waypoint, color: Int, labelScale: Float) {
            val box = AABB(w.x.toDouble(), w.y.toDouble(), w.z.toDouble(), w.x + 1.0, w.y + 1.0, w.z + 1.0)
            if (config.throughWalls) {
                newWallBoxes += WaypointBox(box = { box }, color = { color }, style = style)
            } else {
                val setting = HitboxSetting(color).also { it.enabled = true; it.style = style }
                newBoxes += box to { setting }
            }
            if (config.showNames && w.name.isNotBlank()) newLabels += Label(w.name, Vec3(w.x + 0.5, w.y + 1.4, w.z + 0.5), labelScale)
        }

        for (group in groups) {
            val groupColor = group.color?.current()
            if (!group.ordered) {
                for (w in group.waypoints) if (w.enabled) add(w, groupColor ?: w.color, 1f)
                continue
            }
            val current = group.currentIndex.coerceIn(0, group.waypoints.size - 1)
            val next = step(group, 1)
            val previous = step(group, -1)
            for ((index, w) in group.waypoints.withIndex()) {
                if (!w.enabled) continue
                when (index) {
                    current -> add(w, groupColor ?: CURRENT_COLOR, 1f)
                    next -> add(w, groupColor?.let { withAlpha(it, 0.8) } ?: NEXT_COLOR, 1.6f)
                    previous -> add(w, groupColor?.let { withAlpha(it, 0.4) } ?: PREVIOUS_COLOR, 1f)
                }
            }
            if (config.showLine) {
                val target = group.waypoints[next ?: current]
                val color = groupColor ?: if (next != null) NEXT_COLOR else CURRENT_COLOR
                val width = config.tracerWidth.coerceIn(1, 8).toDouble()
                newTracers += Tracer(point = { target.center() }, color = { color }, width = { width })
            }
        }
        wallBoxes = newWallBoxes
        boxes = newBoxes
        tracers = newTracers
        labels = newLabels
    }
}
