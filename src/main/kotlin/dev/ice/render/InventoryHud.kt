package dev.ice.render

import dev.ice.Ice.mc
import dev.ice.config.Position
import dev.ice.features.HudLine
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen

/**
 * HUD elements drawn on top of open menus with clickable words (like the Session / Total switch of the
 * Pest Profit Tracker): Slayer Profit Tracker, Sack Display.
 */
object InventoryHud {
    /** A clickable word in line [line]: drawn after [before] (the text in front of it on that line). */
    class Button(val line: Int, val before: String, val text: String, val onClick: () -> Unit)

    class Display(val lines: List<HudLine>, val buttons: List<Button>)

    interface Overlay {
        val position: Position
        val perfLabel: String

        /** What to draw on [screen], null = nothing. Called up to 10 times a second (cached in between). */
        fun inventoryDisplay(screen: AbstractContainerScreen<*>): Display?
    }

    private val overlays = ArrayList<Overlay>()
    private val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())

    private class Cached(val display: Display?, val size: Pair<Int, Int>, val time: Long)

    private val cache = HashMap<Overlay, Cached>()

    /** Click areas of the last frame (screen coordinates). */
    private class Hit(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    private var hits: List<Hit> = emptyList()

    fun add(overlay: Overlay) {
        overlays += overlay
    }

    /** Rebuild at once (after a click). */
    fun refresh() = cache.clear()

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            cache.clear()
            ScreenEvents.afterExtract(screen).register { s, graphics, _, _, _ ->
                if (s is AbstractContainerScreen<*>) draw(s, graphics)
            }
            ScreenMouseEvents.allowMouseClick(screen).register { _, event -> !click(event.x(), event.y()) }
        }
    }

    private fun draw(screen: AbstractContainerScreen<*>, g: net.minecraft.client.gui.GuiGraphicsExtractor) {
        val newHits = ArrayList<Hit>()
        if (!mc.gui.hud.isHidden) {
            val now = System.currentTimeMillis()
            for (overlay in overlays) {
                // Lines and their size (font measuring) are rebuilt 10 times a second, not every frame
                val cached = cache[overlay]?.takeIf { now - it.time < 100 } ?: run {
                    val d = runCatching { overlay.inventoryDisplay(screen) }.getOrNull()
                    Cached(d, d?.let { HudRenderer.size(it.lines) } ?: (0 to 0), now).also { cache[overlay] = it }
                }
                val display = cached.display ?: continue
                if (display.lines.isEmpty()) continue
                dev.ice.utils.Perf.measure("menu: " + overlay.perfLabel) {
                    val size = cached.size
                    HudRenderer.renderLines(g, overlay.position, display.lines, size)
                    newHits += hitsOf(overlay.position, display, size)
                }
            }
        }
        hits = newHits
    }

    private fun hitsOf(position: Position, display: Display, size: Pair<Int, Int>): List<Hit> {
        if (display.buttons.isEmpty()) return emptyList()
        val font = mc.font
        val scale = position.scale
        val (ox, oy) = HudRenderer.clampedOrigin(position, display.lines, size)
        return display.buttons.mapNotNull { b ->
            val line = display.lines.getOrNull(b.line) ?: return@mapNotNull null
            val lineY = oy + (display.lines.take(b.line).sumOf { HudRenderer.lineHeight(it) } * scale).toInt()
            val lineH = (HudRenderer.lineHeight(line) * scale).toInt()
            // Small icons are drawn in front of the text
            val iconW = if (line.smallIcon != null) 10 else 0
            val x1 = ox + ((iconW + font.width(b.before)) * scale).toInt()
            val x2 = x1 + (font.width(b.text) * scale).toInt()
            Hit(x1, lineY, x2, lineY + lineH, b.onClick)
        }
    }

    /** true = the click was on a button (consumed). */
    private fun click(x: Double, y: Double): Boolean {
        val hit = hits.firstOrNull { x >= it.x1 && x < it.x2 && y >= it.y1 && y < it.y2 } ?: return false
        hit.onClick()
        refresh()
        return true
    }
}
