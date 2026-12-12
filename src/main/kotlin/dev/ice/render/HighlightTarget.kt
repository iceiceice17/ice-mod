package dev.ice.render

import dev.ice.config.HitboxStyle
import net.minecraft.world.entity.Entity

/** Something HitboxRenderer draws a box around (depth tested, visual only). */
interface HighlightTarget {
    val entity: Entity
    val color: Int
    /** Visual size multiplier, 1.0..2.0. */
    val scale: Double
    /** Outline / filled / both. */
    val style: HitboxStyle get() = HitboxStyle.OUTLINE
    /** Line thickness multiplier (1.0 = default). */
    val thickness: Double get() = 1.0
    /** Checked every frame: false = don't draw (mob gone, teleported away from its nametag, invisible...). */
    val valid: Boolean get() = !entity.isRemoved

    /** Box to draw instead of the entity's own (given its interpolated box), e.g. the head of an armor stand. */
    fun box(entityBox: net.minecraft.world.phys.AABB): net.minecraft.world.phys.AABB = entityBox
}

/** A line from your crosshair to a waypoint (Ordered Waypoints, Metal Detector). [point] = null: nothing to draw now. */
class Tracer(val point: () -> DoubleArray?, val color: () -> Int, val width: () -> Double)

/** A waypoint box seen through walls (Ordered Waypoints "Through walls"): [box] is asked every frame (null = nothing now). */
class WaypointBox(val box: () -> net.minecraft.world.phys.AABB?, val color: () -> Int, val style: HitboxStyle, val thickness: Double = 1.5)
