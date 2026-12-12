package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HighlightRule
import dev.ice.config.HighlightType
import dev.ice.config.HitboxStyle
import dev.ice.data.Islands
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * Custom Highlight -> create / edit a rule: 1. what to highlight (type + its text), 2. area (islands),
 * 3. color, sound alert; a preview card of the rule. [editing] null = a new rule.
 * Changes are made on a copy: Cancel leaves the rule as it was.
 */
class HighlightRuleScreen(
    private val parent: Screen?,
    private val editing: HighlightRule?,
) : Screen(Component.literal("ICE - Highlight rule")) {

    private val rule: HighlightRule = editing?.copy() ?: HighlightRule()

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    private val hitboxes = mutableListOf<Hitbox>()
    private var typeOpen = false

    private lateinit var nameBox: EditBox
    private lateinit var textBox: EditBox
    private lateinit var hpBox: EditBox

    private var px = 0
    private var py = 0
    private var pw = 0
    private var ph = 0

    /** Width slider position (set while drawing) and whether it's being dragged. */
    private var sliderX1 = 0
    private var sliderX2 = 0
    private var sliderY = 0
    private var dragging = false

    private fun setWidth(mouseX: Double) {
        val t = ((mouseX - sliderX1) / (sliderX2 - sliderX1).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        rule.thickness = Math.round((0.5 + t * 3.5) * 10) / 10.0
    }

    override fun init() {
        nameBox = box("Rule name", rule.name, 32) { rule.name = it }
        textBox = box("Text", rule.text, 64) { rule.text = it }
        hpBox = box("Any", rule.maxHp, 12) { rule.maxHp = it }
        if (editing == null) setInitialFocus(textBox)
    }

    private fun box(hint: String, value: String, max: Int, set: (String) -> Unit): EditBox {
        val b = EditBox(mc.font, 0, 0, 100, 14, Component.literal(hint))
        b.setMaxLength(max)
        b.setHint(Component.literal("§8$hint"))
        b.setValue(value)
        b.setResponder(set)
        addWidget(b)
        return b
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (Theme.blur) runCatching { extractBlurredBackground(context) }
        context.fill(0, 0, width, height, Theme.BACKDROP)
    }

    private val openAnim = Anim.Open()

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        openAnim.begin(context)
        try {
            drawWindow(context, mouseX, mouseY)
        } finally {
            openAnim.end(context, px, py, px + pw, py + ph)
        }
    }

    private fun inside(mx: Int, my: Int, x1: Int, y1: Int, x2: Int, y2: Int) = mx in x1 until x2 && my in y1 until y2

    private fun button(context: GuiGraphicsExtractor, text: String, x1: Int, y1: Int, x2: Int, y2: Int, mx: Int, my: Int, active: Boolean = true, onClick: () -> Unit) {
        val hover = active && !typeOpen && inside(mx, my, x1, y1, x2, y2)
        context.fill(x1, y1, x2, y2, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        Theme.frame(context, x1, y1, x2, y2)
        val font = mc.font
        context.themed(font, text, (x1 + x2) / 2 - font.width(text) / 2, (y1 + y2) / 2 - 4, if (active) Theme.TEXT else Theme.TEXT_DIM, false)
        if (active) hitboxes += Hitbox(x1, y1, x2, y2, onClick)
    }

    private fun label(context: GuiGraphicsExtractor, text: String, x: Int, y: Int) =
        context.themed(mc.font, text, x, y, Theme.TEXT_DIM, false)

    private fun placeBox(context: GuiGraphicsExtractor, b: EditBox, x: Int, y: Int, w: Int, mx: Int, my: Int, show: Boolean) {
        b.visible = show
        if (!show) return
        b.setX(x)
        b.setY(y)
        b.setWidth(w)
        b.extractRenderState(context, mx, my, 0f)
    }

    private fun drawWindow(context: GuiGraphicsExtractor, mx: Int, my: Int) {
        hitboxes.clear()
        val font = mc.font
        pw = (width - 20).coerceAtMost(420)
        ph = (height - 20).coerceAtMost(272)
        px = (width - pw) / 2
        py = (height - ph) / 2
        Theme.panel(context, px, py, px + pw, py + ph)
        Theme.header(context, px, py, px + pw, py + 30)
        context.themed(font, "§f§l" + if (editing == null) "Create highlight rule" else "Edit highlight rule", px + 8, py + 6, -1, true)
        context.themed(font, "§7The preview updates while you configure it.", px + 8, py + 18, -1, false)

        val colW = (pw - 24) / 2
        val lx = px + 8
        val rx = lx + colW + 8
        var y = py + 36

        // ---- 1. What should be highlighted ----
        context.themed(font, "§71  §fWhat should be highlighted?", lx, y, -1, false)
        y += 12
        val typeY = y
        // The dropdown itself is drawn last (on top); here only its closed box
        val typeHover = inside(mx, my, lx, y, lx + colW, y + 16)
        context.fill(lx, y, lx + colW, y + 16, if (typeHover || typeOpen) Theme.CONTROL_HOVER else Theme.CONTROL)
        Theme.frame(context, lx, y, lx + colW, y + 16)
        context.themed(font, rule.type.displayName, lx + 6, y + 4, Theme.TEXT, false)
        context.themed(font, if (typeOpen) "▲" else "▼", lx + colW - 10, y + 4, Theme.TEXT_DIM, false)
        if (!typeOpen) hitboxes += Hitbox(lx, y, lx + colW, y + 16) { typeOpen = true }
        y += 19
        context.themed(font, "§8" + rule.type.hint, lx, y, -1, false)
        y += 13

        val field = rule.type.field
        if (field != null) label(context, field, lx, y)
        placeBox(context, textBox, lx, y + 10, colW, mx, my, field != null && !typeOpen)
        y += 30
        val hpShown = rule.type == HighlightType.NAME
        if (hpShown) label(context, "MAX HP (OPTIONAL)", lx, y)
        placeBox(context, hpBox, lx, y + 10, 70, mx, my, hpShown && !typeOpen)
        y += 30
        label(context, "RULE NAME (OPTIONAL)", lx, y)
        placeBox(context, nameBox, lx, y + 10, colW, mx, my, !typeOpen)

        // ---- 2. Area ----
        var ry = py + 36
        context.themed(font, "§72  §fArea", rx, ry, -1, false)
        ry += 12
        button(context, trimTo(Islands.label(rule.islands), colW - 12), rx, ry, rx + colW, ry + 16, mx, my) {
            mc.gui.setScreen(IslandSelectScreen(this, rule.islands, "Highlight area"))
        }
        ry += 24

        // ---- 3. Appearance and actions ----
        context.themed(font, "§73  §fAppearance and actions", rx, ry, -1, false)
        ry += 12
        // Style carousel: ◀ Outline ▶ (left half = previous, right half = next) + the color (click = picker)
        val styles = HitboxStyle.entries
        val carX2 = rx + colW - 22
        button(context, "◀  " + rule.style.displayName + "  ▶", rx, ry, carX2, ry + 16, mx, my) {}
        hitboxes.removeAt(hitboxes.size - 1)
        if (!typeOpen) {
            val mid = (rx + carX2) / 2
            hitboxes += Hitbox(rx, ry, mid, ry + 16) { rule.style = styles[(rule.style.ordinal + styles.size - 1) % styles.size] }
            hitboxes += Hitbox(mid, ry, carX2, ry + 16) { rule.style = styles[(rule.style.ordinal + 1) % styles.size] }
        }
        val cX1 = rx + colW - 18
        Theme.frame(context, cX1, ry, rx + colW, ry + 16)
        context.fill(cX1 + 1, ry + 1, rx + colW - 1, ry + 15, rule.colorSetting.current())
        if (!typeOpen) hitboxes += Hitbox(cX1, ry, rx + colW, ry + 16) {
            mc.gui.setScreen(ColorPickerScreen(this, "Highlight color", rule.colorSetting))
        }
        ry += 20
        // Line width slider (0.5..4.0)
        label(context, "Width", rx, ry + 2)
        val slX1 = rx + 36
        val slX2 = rx + colW - 30
        sliderX1 = slX1
        sliderX2 = slX2
        sliderY = ry
        val t = ((rule.thickness - 0.5) / 3.5).coerceIn(0.0, 1.0)
        val kx = slX1 + ((slX2 - slX1) * t).toInt()
        context.fill(slX1, ry + 5, slX2, ry + 7, Theme.CONTROL)
        context.fill(slX1, ry + 5, kx, ry + 7, Theme.ACCENT)
        context.fill(kx - 2, ry, kx + 3, ry + 12, Theme.KNOB)
        context.themed(font, "%.1f".format(rule.thickness), slX2 + 6, ry + 2, Theme.TEXT, false)
        ry += 18
        // ♪ next to the switch: the sound of this rule
        run {
            val nx2 = rx + colW - 38
            val nx1 = nx2 - 16
            val hover = !typeOpen && inside(mx, my, nx1, ry + 3, nx2, ry + 19)
            val custom = dev.ice.utils.Sounds.entry(rule.soundId) != null
            val rowY = ry
            ry = toggleRow(context, "Sound alert", "Once when a new target appears", rule.sound, rx, ry, colW, mx, my) { rule.sound = !rule.sound }
            // Clicks go to the last hitbox: added after the row so the ♪ wins over the row's switch
            if (!typeOpen) hitboxes += Hitbox(nx1, rowY + 3, nx2, rowY + 19) {
                mc.gui.setScreen(SoundPickScreen(this, "Custom Highlight", { rule.soundId }, { rule.soundId = it }))
            }
            context.fill(nx1, ry - 25 + 3, nx2, ry - 25 + 19, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
            context.themed(font, if (hover || custom) "§b♪" else "§7♪", (nx1 + nx2) / 2 - 2, ry - 25 + 7, -1, false)
        }

        // Preview card
        context.fill(rx, ry, rx + colW, ry + 26, Theme.ROW)
        Theme.frame(context, rx, ry, rx + colW, ry + 26)
        context.fill(rx + 6, ry + 9, rx + 14, ry + 17, rule.colorSetting.current())
        context.themed(font, "§f" + trimTo(rule.displayName(), colW - 26), rx + 20, ry + 4, -1, false)
        val area = if (rule.islands.isEmpty()) "Everywhere" else Islands.label(rule.islands)
        val extras = listOfNotNull(rule.style.displayName, if (rule.sound) "Sound" else null)
        context.themed(font, "§7" + trimTo("$area • ${extras.joinToString(" • ")}", colW - 26), rx + 20, ry + 15, -1, false)

        // ---- Bottom ----
        val by = py + ph - 22
        val canSave = rule.type == HighlightType.MOUNTED || rule.text.isNotBlank()
        button(context, "Cancel", px + pw - 128, by, px + pw - 70, by + 16, mx, my) { onClose() }
        button(context, if (editing == null) "Create" else "Save", px + pw - 64, by, px + pw - 8, by + 16, mx, my, active = canSave) { save() }

        // Type dropdown on top of everything
        if (typeOpen) {
            val itemH = 13
            val types = HighlightType.entries
            val top = typeY + 17
            val bottom = top + types.size * itemH + 4
            context.fill(lx, top, lx + colW, bottom, Theme.PANEL)
            Theme.frame(context, lx, top, lx + colW, bottom)
            types.forEachIndexed { i, t ->
                val iy = top + 2 + i * itemH
                val hover = inside(mx, my, lx, iy, lx + colW, iy + itemH)
                if (hover) context.fill(lx + 1, iy, lx + colW - 1, iy + itemH, Theme.ROW_HOVER)
                context.themed(font, t.displayName, lx + 6, iy + 3, if (t == rule.type) Theme.ACCENT else Theme.TEXT, false)
                hitboxes += Hitbox(lx, iy, lx + colW, iy + itemH) {
                    rule.type = t
                    typeOpen = false
                }
            }
        }
    }

    /** A switch row with a title and a hint; returns the y below it. */
    private fun toggleRow(context: GuiGraphicsExtractor, title: String, hint: String, on: Boolean, x: Int, y: Int, w: Int, mx: Int, my: Int, toggle: () -> Unit): Int {
        val hover = !typeOpen && inside(mx, my, x, y, x + w, y + 22)
        context.fill(x, y, x + w, y + 22, if (hover) Theme.ROW_HOVER else Theme.ROW)
        Theme.frame(context, x, y, x + w, y + 22)
        context.themed(mc.font, title, x + 6, y + 3, Theme.TEXT, false)
        context.themed(mc.font, "§8$hint", x + 6, y + 12, -1, false)
        Anim.switch(context, x + w - 32, y + 6, on, "rule/$title")
        if (!typeOpen) hitboxes += Hitbox(x, y, x + w, y + 22, toggle)
        return y + 25
    }

    private fun trimTo(text: String, maxWidth: Int): String {
        val font = mc.font
        if (font.width(text) <= maxWidth) return text
        var t = text
        while (t.isNotEmpty() && font.width("$t...") > maxWidth) t = t.dropLast(1)
        return "$t..."
    }

    private fun save() {
        rule.text = rule.text.trim()
        rule.name = rule.name.trim()
        if (editing != null) editing.setFrom(rule) else Config.data.customHighlight.rules.add(rule)
        Config.save()
        mc.gui.setScreen(parent)
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (dragging) {
            setWidth(event.x())
            return true
        }
        return super.mouseDragged(event, dx, dy)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging) {
            dragging = false
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()
        if (!typeOpen && mx in (sliderX1 - 3)..(sliderX2 + 3) && my in sliderY until sliderY + 12) {
            dragging = true
            setWidth(event.x())
            return true
        }
        // Last added first: the open dropdown is on top
        for (box in hitboxes.asReversed()) {
            if (inside(mx, my, box.x1, box.y1, box.x2, box.y2)) {
                box.onClick()
                return true
            }
        }
        if (typeOpen) {
            typeOpen = false
            return true
        }
        return super.mouseClicked(event, doubled)
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        mc.gui.setScreen(parent)
    }
}
