package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.CustomColor
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * Color picker (like SkyHanni / MoulConfig): saturation-brightness square, hue bar on the right,
 * transparency bar at the bottom, HEX field (#RRGGBBAA), chroma toggle.
 * Click or drag in any area. Click outside the panel or press Esc to close.
 *
 * With [hitbox]: hitbox settings window - on the left the on/off switch, size (if [sizable]), line thickness
 * and style (Outline / Filled / Filled + Outline); on the right the color picker. Shown only while enabled.
 */
class ColorPickerScreen(
    private val parent: Screen?,
    private val titleText: String,
    private val color: CustomColor,
    private val hitbox: dev.ice.config.HitboxSetting? = null,
    private val sizable: Boolean = false,
    /** Called when the hitbox gets turned on here. */
    private val onEnable: () -> Unit = {},
    /** false: the color is fixed by the feature (attunement colors) - the right side only explains it. */
    private val colorEditable: Boolean = true,
    /** Shown instead of the color picker when [colorEditable] is false: text + color swatches. */
    private val fixedColors: List<Pair<String, Int>> = emptyList(),
) : Screen(Component.literal("ICE - Color")) {

    private enum class Area { SV, HUE, ALPHA, SLIDER }

    /** A slider of the left column (screen coordinates set every frame). */
    private class Slider(
        val label: String, val min: Double, val max: Double, val step: Double,
        val get: () -> Double, val set: (Double) -> Unit,
    ) {
        var x1 = 0
        var x2 = 0
        var y = 0
    }

    private val sliders: List<Slider> = buildList {
        val h = hitbox ?: return@buildList
        if (sizable) add(Slider("Size", 1.0, 2.0, 0.05, { h.scale }, { h.scale = it }))
        add(Slider("Thickness", 0.5, 4.0, 0.25, { h.thickness }, { h.thickness = it }))
    }
    private var activeSlider: Slider? = null

    /** Style buttons: x1, y1, x2, y2 per style. */
    private val styleHits = HashMap<dev.ice.config.HitboxStyle, IntArray>()

    /** Width of the hitbox column on the left (0 = plain color picker). */
    private val leftW = if (hitbox != null) 150 else 0
    private val colorShown get() = (hitbox == null || hitbox.enabled) && colorEditable

    // Hitbox column (screen coordinates, computed every frame)
    private var colX = 0
    private var switchY = 0

    // HSV kept separately so the hue doesn't get lost on grey/black colors
    private var hue = 0f
    private var sat = 0f
    private var value = 0f
    private var alpha = 255

    private var dragging: Area? = null
    private var hexBox: EditBox? = null
    private var updatingHex = false

    // Layout (computed every frame)
    private var px = 0
    private var py = 0
    private var panelW = 0
    private var panelH = 0
    private var svX = 0
    private var svY = 0
    private val svW = 160
    private val svH = 100
    private var hueX = 0
    private val hueW = 12
    private var alphaY = 0
    private val alphaH = 10
    private var chromaY = 0
    private var doneY = 0

    init {
        val rgb = color.argb and 0xFFFFFF
        val hsv = rgbToHsv(rgb)
        hue = hsv[0]; sat = hsv[1]; value = hsv[2]
        alpha = (color.argb ushr 24) and 0xFF
    }

    override fun init() {
        super.init()
        val box = EditBox(mc.font, 0, 0, 90, 14, Component.literal("Hex"))
        box.setMaxLength(9)
        box.setResponder { text -> if (!updatingHex) onHexTyped(text) }
        addWidget(box)
        hexBox = box
        refreshHex()
    }

    private fun layout() {
        panelW = leftW + 10 + svW + 8 + hueW + 8 + 44 + 10
        panelH = 30 + svH + 8 + alphaH + 10 + 14 + 10 + 12 + 10 + 18 + 8
        px = (width - panelW) / 2
        py = (height - panelH) / 2
        colX = px + 10
        switchY = py + 30
        svX = px + 10 + leftW
        svY = py + 30
        hueX = svX + svW + 8
        alphaY = svY + svH + 8
        chromaY = alphaY + alphaH + 10 + 14 + 10
        doneY = py + panelH - 26
    }

    private fun apply() {
        if (color.chroma) color.chroma = false
        val rgb = CustomColor.hsvToRgb(hue.coerceIn(0f, 0.9999f), sat, value)
        color.argb = (alpha shl 24) or rgb
        refreshHex()
    }

    private fun refreshHex() {
        val box = hexBox ?: return
        updatingHex = true
        box.setValue("#%06X%02X".format(color.argb and 0xFFFFFF, (color.argb ushr 24) and 0xFF))
        updatingHex = false
    }

    private fun onHexTyped(text: String) {
        val hex = text.trim().removePrefix("#")
        if (hex.length != 6 && hex.length != 8) return
        val parsed = hex.toLongOrNull(16) ?: return
        val rgb: Int
        val a: Int
        if (hex.length == 6) {
            rgb = parsed.toInt(); a = alpha
        } else {
            rgb = (parsed ushr 8).toInt(); a = (parsed and 0xFF).toInt()
        }
        val hsv = rgbToHsv(rgb)
        hue = hsv[0]; sat = hsv[1]; value = hsv[2]; alpha = a
        color.chroma = false
        color.argb = (alpha shl 24) or (rgb and 0xFFFFFF)
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        // Transparent style: the game behind is blurred (the dimming stays the same in every style)
        if (Theme.blur) runCatching { extractBlurredBackground(context) }
        context.fill(0, 0, width, height, Theme.BACKDROP)
    }

    private val openAnim = Anim.Open()

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        // Opening: slides up a few pixels and fades in
        openAnim.begin(context)
        try {
            drawWindow(context, mouseX, mouseY, delta)
        } finally {
            openAnim.end(context, px, py, px + panelW, py + panelH)
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun drawWindow(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        layout()
        val font = mc.font

        Theme.panel(context, px, py, px + panelW, py + panelH)
        Theme.header(context, px, py, px + panelW, py + 22)
        context.themed(font, "§b❄ §f§l$titleText", px + 8, py + 7, -1, true)

        if (hitbox != null) drawHitboxColumn(context, mouseX, mouseY)
        hexBox?.visible = colorShown
        if (!colorShown) {
            val cx = svX + (panelW - leftW - 20) / 2
            if (!colorEditable && fixedColors.isNotEmpty()) {
                // Fixed colors (e.g. attunements): a swatch + name per color
                val hint = "§7Colors are set by the attunement"
                context.themed(font, hint, cx - font.width(hint) / 2, svY + 4, -1, false)
                fixedColors.forEachIndexed { i, (name, c) ->
                    val ry = svY + 22 + i * 18
                    drawChecker(context, svX + 20, ry, svX + 34, ry + 14, 4)
                    context.fill(svX + 20, ry, svX + 34, ry + 14, c)
                    context.themed(font, name, svX + 42, ry + 3, Theme.TEXT, false)
                }
            } else {
                val hint = "§7Enable the hitbox to change its color"
                context.themed(font, hint, cx - font.width(hint) / 2, svY + svH / 2, -1, false)
            }
            drawDone(context, mouseX, mouseY)
            return
        }

        // Saturation (x) / brightness (y) square: one vertical gradient per 2-px column, full color -> black.
        // (Brightness scales the color linearly, so the gradient is exact.) 80 draws instead of 4,000 cells,
        // which dropped the FPS from ~220 to ~20 while this window was open.
        val h = hue.coerceIn(0f, 0.9999f)
        val step = 2
        var cx = 0
        while (cx < svW) {
            val s = cx.toFloat() / (svW - 1)
            val top = CustomColor.hsvToRgb(h, s, 1f) or 0xFF000000.toInt()
            context.fillGradient(svX + cx, svY, svX + cx + step, svY + svH, top, 0xFF000000.toInt())
            cx += step
        }
        // Marker
        val mx = svX + (sat * (svW - 1)).toInt()
        val my = svY + ((1f - value) * (svH - 1)).toInt()
        context.fill(mx - 3, my - 3, mx + 4, my + 4, 0xFF000000.toInt())
        context.fill(mx - 2, my - 2, mx + 3, my + 3, 0xFFFFFFFF.toInt())
        context.fill(mx - 1, my - 1, mx + 2, my + 2, (color.argb and 0xFFFFFF) or 0xFF000000.toInt())

        // Hue bar (vertical): 6 gradients between the pure hues (red, yellow, green, cyan, blue, magenta, red)
        for (i in 0 until 6) {
            val y1 = svY + svH * i / 6
            val y2 = svY + svH * (i + 1) / 6
            val c1 = CustomColor.hsvToRgb((i / 6f).coerceAtMost(0.9999f), 1f, 1f) or 0xFF000000.toInt()
            val c2 = CustomColor.hsvToRgb(((i + 1) / 6f).let { if (it >= 1f) 0f else it }, 1f, 1f) or 0xFF000000.toInt()
            context.fillGradient(hueX, y1, hueX + hueW, y2, c1, c2)
        }
        val hy = svY + (hue * svH).toInt().coerceIn(0, svH - 1)
        context.fill(hueX - 2, hy - 1, hueX + hueW + 2, hy + 2, 0xFFFFFFFF.toInt())

        // Preview with checkerboard (shows transparency)
        val pvX = hueX + hueW + 8
        val pvW = 44
        drawChecker(context, pvX, svY, pvX + pvW, svY + 44, 6)
        context.fill(pvX, svY, pvX + pvW, svY + 44, color.current())

        // Transparency bar (horizontal, at the bottom)
        val aX1 = svX
        val aX2 = hueX + hueW
        drawChecker(context, aX1, alphaY, aX2, alphaY + alphaH, 5)
        val rgbOnly = color.argb and 0xFFFFFF
        val aw = aX2 - aX1
        var ax = 0
        while (ax < aw) {
            val a = (ax * 255 / (aw - 1)).coerceIn(0, 255)
            context.fill(aX1 + ax, alphaY, aX1 + ax + 4, alphaY + alphaH, (a shl 24) or rgbOnly)
            ax += 4
        }
        val ak = aX1 + alpha * (aw - 1) / 255
        context.fill(ak - 1, alphaY - 2, ak + 2, alphaY + alphaH + 2, 0xFFFFFFFF.toInt())
        context.themed(font, "§7${alpha * 100 / 255}%", aX2 + 8, alphaY + 1, -1, false)

        // Hex
        val hexY = alphaY + alphaH + 10
        context.themed(font, "§7Hex:", svX, hexY + 3, -1, false)
        hexBox?.let {
            it.setX(svX + 28)
            it.setY(hexY)
            it.setWidth(90)
            it.extractRenderState(context, mouseX, mouseY, delta)
        }

        // Chroma
        val chX1 = svX
        val chX2 = chX1 + 26
        Anim.switch(context, chX1, chromaY, color.chroma, "color/color.chroma")
        context.themed(font, "Chroma (rainbow)", chX2 + 6, chromaY + 1, Theme.TEXT, false)

        drawDone(context, mouseX, mouseY)
    }

    private fun drawHitboxColumn(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val font = mc.font
        val setting = hitbox ?: return
        val colX2 = colX + leftW - 14
        styleHits.clear()
        // Column background and separator
        context.fill(colX - 2, switchY - 2, colX2, doneY - 8, Theme.ROW)
        context.fill(colX2 + 4, switchY - 2, colX2 + 5, doneY - 8, Theme.ACCENT_DIM)

        // On / off
        val rowHover = mouseX in colX until colX2 && mouseY in switchY until switchY + 18
        if (rowHover) context.fill(colX - 2, switchY - 2, colX2, switchY + 18, Theme.SECTION_HOVER)
        val what = "Hitbox"
        context.themed(font, what, colX + 4, switchY + 4, Theme.TEXT, false)
        val sx2 = colX2 - 6
        val sx1 = sx2 - 26
        Anim.switch(context, sx1, switchY + 3, setting.enabled, "color/setting.enabled")

        if (!setting.enabled) {
            context.themed(font, "§8$what is off", colX + 4, switchY + 26, -1, false)
            return
        }

        var y = switchY + 26
        // Sliders (size, thickness)
        for (slider in sliders) {
            context.themed(font, slider.label, colX + 4, y, Theme.TEXT, false)
            val valueText = "§7%.2f".format(slider.get())
            context.themed(font, valueText, colX2 - 6 - font.width(valueText), y, -1, false)
            slider.x1 = colX + 4
            slider.x2 = colX2 - 10
            slider.y = y + 12
            val ratio = ((slider.get() - slider.min) / (slider.max - slider.min)).coerceIn(0.0, 1.0)
            context.fill(slider.x1, slider.y + 4, slider.x2, slider.y + 8, Theme.CONTROL)
            val kx = slider.x1 + ((slider.x2 - slider.x1) * ratio).toInt()
            context.fill(slider.x1, slider.y + 4, kx, slider.y + 8, Theme.ACCENT)
            context.fill(kx - 2, slider.y, kx + 3, slider.y + 12, Theme.KNOB)
            y += 30
        }

        // Style: Outline / Filled / Filled + Outline
        run {
            context.themed(font, "Style", colX + 4, y, Theme.TEXT, false)
            val styles = dev.ice.config.HitboxStyle.entries
            // Outline | Filled on the first row, Filled Outline below
            val labels = listOf("Outline", "Filled", "Filled Outline")
            val half = (colX2 - 6 - (colX + 4) - 4) / 2
            styles.forEachIndexed { i, style ->
                val bx1 = if (i % 2 == 1) colX + 4 + half + 4 else colX + 4
                val bw = if (i == 2 && styles.size == 3) half * 2 + 4 else half
                val by1 = y + 11 + if (i >= 2) 16 else 0
                val selected = setting.style == style
                val hover = mouseX in bx1 until bx1 + bw && mouseY in by1 until by1 + 14
                context.fill(bx1, by1, bx1 + bw, by1 + 14, if (selected) Theme.CONTROL_HOVER else if (hover) Theme.SECTION_HOVER else Theme.CONTROL)
                if (selected) context.fill(bx1, by1 + 13, bx1 + bw, by1 + 14, Theme.ACCENT)
                context.themed(font, labels[i], bx1 + bw / 2 - font.width(labels[i]) / 2, by1 + 3, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
                styleHits[style] = intArrayOf(bx1, by1, bx1 + bw, by1 + 14)
            }
            y += 48
        }

        // Preview with the chosen color (box in its style)
        val pvBottom = doneY - 14
        if (pvBottom - y > 24) {
            context.themed(font, "§7Preview", colX + 4, y, -1, false)
            val areaTop = y + 12
            val c = color.current()
            val t = setting.thickness.coerceIn(0.5, 4.0)
            val line = maxOf(1, Math.round(t).toInt())
            run {
                val maxSide = minOf(pvBottom - areaTop, colX2 - colX - 12)
                val side = (maxSide * (if (sizable) setting.scale / 2.0 else 0.75)).toInt().coerceAtLeast(8)
                val bx = colX + (colX2 - colX) / 2 - side / 2
                val by = areaTop + (maxSide - side) / 2
                if (setting.style != dev.ice.config.HitboxStyle.OUTLINE) {
                    val fillAlpha = if (setting.style == dev.ice.config.HitboxStyle.FILLED) (c ushr 24) else (c ushr 24) / 3
                    context.fill(bx, by, bx + side, by + side, (c and 0x00FFFFFF) or (fillAlpha shl 24))
                }
                if (setting.style != dev.ice.config.HitboxStyle.FILLED) {
                    context.fill(bx, by, bx + side, by + line, c)
                    context.fill(bx, by + side - line, bx + side, by + side, c)
                    context.fill(bx, by, bx + line, by + side, c)
                    context.fill(bx + side - line, by, bx + side, by + side, c)
                }
            }
        }
    }

    private fun drawDone(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val font = mc.font
        val hover = mouseX in (px + 8) until (px + panelW - 8) && mouseY in doneY until (doneY + 18)
        context.fill(px + 8, doneY, px + panelW - 8, doneY + 18, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        val done = "Done"
        context.themed(font, done, px + panelW / 2 - font.width(done) / 2, doneY + 5, -1, false)
    }

    private fun drawChecker(context: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, size: Int) {
        var y = y1
        var row = 0
        while (y < y2) {
            var x = x1
            var col = 0
            while (x < x2) {
                val c = if ((row + col) % 2 == 0) 0xFF555555.toInt() else 0xFF888888.toInt()
                context.fill(x, y, minOf(x + size, x2), minOf(y + size, y2), c)
                x += size; col++
            }
            y += size; row++
        }
    }

    private fun areaAt(x: Double, y: Double): Area? = when {
        hitbox != null && hitbox.enabled && sliderAt(x, y) != null -> Area.SLIDER
        !colorShown -> null
        x >= svX && x < svX + svW && y >= svY && y < svY + svH -> Area.SV
        x >= hueX - 2 && x < hueX + hueW + 2 && y >= svY && y < svY + svH -> Area.HUE
        x >= svX && x < hueX + hueW && y >= alphaY - 2 && y < alphaY + alphaH + 2 -> Area.ALPHA
        else -> null
    }

    private fun sliderAt(x: Double, y: Double): Slider? =
        sliders.firstOrNull { x >= it.x1 - 4 && x < it.x2 + 4 && y >= it.y - 2 && y < it.y + 14 && it.x2 > it.x1 }

    private fun update(area: Area, x: Double, y: Double) {
        when (area) {
            Area.SV -> {
                sat = ((x - svX) / (svW - 1)).toFloat().coerceIn(0f, 1f)
                value = (1f - ((y - svY) / (svH - 1)).toFloat()).coerceIn(0f, 1f)
            }
            Area.HUE -> hue = ((y - svY) / svH).toFloat().coerceIn(0f, 0.9999f)
            Area.ALPHA -> alpha = ((x - svX) * 255 / (hueX + hueW - svX - 1)).toInt().coerceIn(0, 255)
            Area.SLIDER -> {
                val slider = activeSlider ?: return
                val ratio = ((x - slider.x1) / (slider.x2 - slider.x1)).coerceIn(0.0, 1.0)
                val raw = slider.min + (slider.max - slider.min) * ratio
                slider.set((Math.round(raw / slider.step) * slider.step).coerceIn(slider.min, slider.max))
                return
            }
        }
        apply()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val x = event.x()
        val y = event.y()
        areaAt(x, y)?.let {
            setFocused(null)
            dragging = it
            if (it == Area.SLIDER) activeSlider = sliderAt(x, y)
            update(it, x, y)
            return true
        }
        if (hitbox != null && hitbox.enabled) {
            for ((style, r) in styleHits) {
                if (x >= r[0] && x < r[2] && y >= r[1] && y < r[3]) {
                    hitbox.style = style
                    Config.save()
                    return true
                }
            }
        }
        hitbox?.let { setting ->
            if (x >= colX && x < colX + leftW - 14 && y >= switchY - 2 && y < switchY + 18) {
                setting.enabled = !setting.enabled
                if (setting.enabled) onEnable()
                Config.save()
                return true
            }
        }
        if (colorShown && y >= chromaY - 2 && y < chromaY + 12 && x >= svX && x < px + panelW - 8) {
            color.chroma = !color.chroma
            return true
        }
        if (x >= px + 8 && x < px + panelW - 8 && y >= doneY && y < doneY + 18) {
            onClose()
            return true
        }
        if (x < px || x >= px + panelW || y < py || y >= py + panelH) {
            onClose()
            return true
        }
        val handled = super.mouseClicked(event, doubled)
        if (!handled) setFocused(null)
        return handled
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        val area = dragging ?: return super.mouseDragged(event, dragX, dragY)
        update(area, event.x(), event.y())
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

    override fun isPauseScreen() = false

    override fun onClose() {
        Config.save()
        mc.gui.setScreen(parent)
    }

    companion object {
        /** 0xRRGGBB -> [h, s, v] in 0..1 */
        fun rgbToHsv(rgb: Int): FloatArray {
            val r = ((rgb shr 16) and 0xFF) / 255f
            val g = ((rgb shr 8) and 0xFF) / 255f
            val b = (rgb and 0xFF) / 255f
            val max = maxOf(r, g, b)
            val min = minOf(r, g, b)
            val d = max - min
            val h = when {
                d == 0f -> 0f
                max == r -> ((g - b) / d).let { if (it < 0) it + 6 else it } / 6f
                max == g -> ((b - r) / d + 2) / 6f
                else -> ((r - g) / d + 4) / 6f
            }
            val s = if (max == 0f) 0f else d / max
            return floatArrayOf(h.coerceIn(0f, 0.9999f), s, max)
        }
    }
}
