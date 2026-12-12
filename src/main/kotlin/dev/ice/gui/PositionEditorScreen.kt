package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.features.Features
import dev.ice.features.HudFeature
import dev.ice.features.HudLine
import dev.ice.render.HudRenderer
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import com.mojang.blaze3d.platform.InputConstants

/**
 * Редактор позиций — упрощённый GuiPositionEditor из SkyHanni (тот, в свою очередь, из NotEnoughUpdates, LGPL).
 * ЛКМ + перетаскивание — двигать, колёсико — масштаб, R — сбросить элемент под курсором, Esc — назад.
 */
class PositionEditorScreen(private val parent: Screen?) : Screen(Component.literal("ICE - Edit Positions")) {

    private class Box(val feature: HudFeature, val lines: List<HudLine>, val x: Int, val y: Int, val w: Int, val h: Int) {
        fun contains(mx: Double, my: Double) = mx >= x && mx <= x + w && my >= y && my <= y + h
    }

    private var dragging: HudFeature? = null
    private var grabX = 0.0
    private var grabY = 0.0
    private var mouseX = 0.0
    private var mouseY = 0.0

    companion object {
        /** "Show all" flag (bottom right): every HUD of the mod, also the ones turned off or not shown here. */
        private var showAll = false
    }

    private fun flagBounds(): IntArray {
        val text = "Show all"
        val w = 14 + mc.font.width(text) + 6
        return intArrayOf(width - w - 6, height - 22, width - 6, height - 6)
    }

    private fun overFlag(mx: Double, my: Double): Boolean {
        val (x1, y1, x2, y2) = flagBounds()
        return mx >= x1 && mx <= x2 && my >= y1 && my <= y2
    }

    private fun boxes(): List<Box> = Features.all.filter { showAll || (it.shownInEditor() && it.isEnabled()) }.map { feature ->
        val real = try {
            feature.lines()
        } catch (_: Exception) {
            emptyList()
        }
        val lines = real.ifEmpty { feature.previewLines() }
        val (w, h) = HudRenderer.size(lines)
        val (x, y) = HudRenderer.clampedOrigin(feature.position, lines)
        Box(feature, lines, x, y, (w * feature.position.scale).toInt(), (h * feature.position.scale).toInt())
    }

    private fun hovered(): Box? = boxes().lastOrNull { it.contains(mouseX, mouseY) }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        context.fill(0, 0, width, height, 0x60050E1C)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        this.mouseX = mouseX.toDouble()
        this.mouseY = mouseY.toDouble()

        val all = boxes()
        val hover = dragging?.let { d -> all.firstOrNull { it.feature == d } } ?: all.lastOrNull { it.contains(this.mouseX, this.mouseY) }

        for (box in all) {
            val isHover = box == hover
            val bg = if (isHover) 0x807FDBFF.toInt() else 0x405BC8F5
            context.fill(box.x - 2, box.y - 2, box.x + box.w + 2, box.y + box.h + 2, bg)
            HudRenderer.renderLines(context, box.feature.position, box.lines)
        }

        val font = mc.font
        val info = if (hover != null) {
            val p = hover.feature.position
            listOf(
                "§b❄ §f${hover.feature.label}" + if (!hover.feature.isEnabled()) " §7(not shown here)" else "",
                "§7x: §e${p.x}§7, y: §e${p.y}§7, scale: §e${"%.2f".format(p.scale)}",
                "§eScroll - resize, R - reset",
            )
        } else {
            listOf(
                "§b❄ §f§lICE §7- Position Editor",
                "§7Drag elements with the mouse. Esc - back.",
            )
        }
        // "Show all" flag
        val (fx1, fy1, fx2, fy2) = flagBounds()
        val flagHover = overFlag(this.mouseX, this.mouseY)
        context.fill(fx1, fy1, fx2, fy2, if (flagHover) 0xC0253A55.toInt() else 0xA0101C2C.toInt())
        context.fill(fx1 + 4, fy1 + 4, fx1 + 12, fy1 + 12, 0xFF7FDBFF.toInt())
        context.fill(fx1 + 5, fy1 + 5, fx1 + 11, fy1 + 11, 0xFF101C2C.toInt())
        if (showAll) context.fill(fx1 + 6, fy1 + 6, fx1 + 10, fy1 + 10, 0xFF7FDBFF.toInt())
        context.text(font, if (showAll) "§fShow all" else "§7Show all", fx1 + 16, fy1 + 4, -1, true)

        var y = 6
        for (line in info) {
            context.text(font, line, (width - font.width(line)) / 2, y, -1, true)
            y += 11
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT && overFlag(event.x(), event.y())) {
            showAll = !showAll
            return true
        }
        if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
            val box = boxes().lastOrNull { it.contains(event.x(), event.y()) }
            if (box != null) {
                dragging = box.feature
                grabX = event.x() - box.x
                grabY = event.y() - box.y
                return true
            }
        }
        return super.mouseClicked(event, doubled)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        val feature = dragging ?: return super.mouseDragged(event, dragX, dragY)
        val box = boxes().firstOrNull { it.feature == feature } ?: return true
        feature.position.x = (event.x() - grabX).toInt().coerceIn(0, (width - box.w).coerceAtLeast(0))
        feature.position.y = (event.y() - grabY).toInt().coerceIn(0, (height - box.h).coerceAtLeast(0))
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging != null) {
            dragging = null
            Config.save()
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        val box = boxes().lastOrNull { it.contains(mouseX, mouseY) }
            ?: return super.mouseScrolled(mouseX, mouseY, horizontalAmount, verticalAmount)
        val pos = box.feature.position
        pos.scale = (pos.scale + verticalAmount.toFloat() * 0.1f).coerceIn(0.5f, 3f)
        Config.save()
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (event.key() == InputConstants.KEY_R) {
            hovered()?.let {
                it.feature.position.set(it.feature.defaultPosition)
                Config.save()
                return true
            }
        }
        return super.keyPressed(event)
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        Config.save()
        mc.gui.setScreen(parent)
    }
}
