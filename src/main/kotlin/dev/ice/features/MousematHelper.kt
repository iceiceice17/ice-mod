package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.MousematConfig
import dev.ice.gui.Theme
import dev.ice.gui.themed
import dev.ice.utils.ItemIcons
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen

/**
 * Farming -> Squeaky Mousemat Helper (like SkyHanni GardenOptimalAngles): when the Squeaky Mousemat sign opens
 * ("Set Yaw Above!" / "Set Pitch Below!"), a window at the bottom left lists the yaw / pitch saved for every crop;
 * clicking one writes them into the sign (yaw on line 1, pitch on line 4). Nothing is sent: you confirm the sign.
 */
object MousematHelper {
    private val config: MousematConfig get() = Config.farming.mousemat

    private val messagesField by lazy { runCatching { AbstractSignEditScreen::class.java.getDeclaredField("messages").apply { isAccessible = true } }.getOrNull() }
    private val lineField by lazy { runCatching { AbstractSignEditScreen::class.java.getDeclaredField("line").apply { isAccessible = true } }.getOrNull() }
    private val setMessage by lazy { runCatching { AbstractSignEditScreen::class.java.getDeclaredMethod("setMessage", String::class.java).apply { isAccessible = true } }.getOrNull() }

    private fun isMousematSign(screen: Screen): Boolean {
        if (screen !is AbstractSignEditScreen) return false
        @Suppress("UNCHECKED_CAST")
        val lines = (messagesField?.get(screen) as? Array<String>) ?: return false
        return lines.getOrNull(1)?.trim() == "Set Yaw Above!" && lines.getOrNull(2)?.trim() == "Set Pitch Below!"
    }

    /** "90 -58.5" -> (90, -58.5). */
    fun parse(text: String): Pair<String, String>? {
        val parts = text.trim().split(Regex("[\\s/;,]+")).filter { it.isNotEmpty() }
        if (parts.size != 2 || parts.any { it.toFloatOrNull() == null }) return null
        return parts[0] to parts[1]
    }

    private fun setLine(screen: AbstractSignEditScreen, line: Int, text: String) {
        val field = lineField ?: return
        val old = field.getInt(screen)
        field.setInt(screen, line)
        setMessage?.invoke(screen, text)
        field.setInt(screen, old)
    }

    private class Row(val crop: String, val yaw: String, val pitch: String, val x1: Int, val y1: Int, val x2: Int, val y2: Int)

    private var rows: List<Row> = emptyList()

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractSignEditScreen) return@register
            ScreenEvents.afterExtract(screen).register { s, g, mouseX, mouseY, _ -> runCatching { draw(s, g, mouseX, mouseY) } }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                if (!config.enabled || !isMousematSign(s)) return@register true
                val x = event.x().toInt()
                val y = event.y().toInt()
                val row = rows.firstOrNull { x in it.x1 until it.x2 && y in it.y1 until it.y2 } ?: return@register true
                setLine(s as AbstractSignEditScreen, 0, row.yaw)
                setLine(s, 3, row.pitch)
                false
            }
        }
    }

    private fun draw(screen: Screen, g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        if (!config.enabled || !isMousematSign(screen)) { rows = emptyList(); return }
        val font = mc.font
        val entries = MousematConfig.CROPS.mapNotNull { crop ->
            parse(config.angles[crop] ?: MousematConfig.DEFAULTS[crop] ?: return@mapNotNull null)?.let { (yaw, pitch) -> Triple(crop, yaw, pitch) }
        }
        val rowH = 18
        val w = (entries.maxOfOrNull { font.width("${it.first} - ${it.second} / ${it.third}") } ?: 80) + 34
        val h = 18 + entries.size * rowH + 4
        val x1 = 6
        val y1 = screen.height - h - 6
        Theme.panel(g, x1, y1, x1 + w, y1 + h)
        g.themed(font, "§b❄ §fSqueaky Mousemat", x1 + 6, y1 + 5, -1, true)
        val list = ArrayList<Row>()
        var y = y1 + 18
        for ((crop, yaw, pitch) in entries) {
            val hover = mouseX in x1 + 3 until x1 + w - 3 && mouseY in y until y + rowH - 1
            g.fill(x1 + 3, y, x1 + w - 3, y + rowH - 1, if (hover) Theme.ROW_HOVER else Theme.ROW)
            g.item(ItemIcons.vanilla(crop), x1 + 5, y)
            g.themed(font, "§a$crop §7- §e$yaw§7 / §e$pitch", x1 + 24, y + 5, -1, false)
            list += Row(crop, yaw, pitch, x1 + 3, y, x1 + w - 3, y + rowH - 1)
            y += rowH
        }
        rows = list
    }
}
