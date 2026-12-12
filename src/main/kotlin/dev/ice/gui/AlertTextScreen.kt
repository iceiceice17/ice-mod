package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/** Small settings window opened by a gear: the text of an alert (& color codes) with a reset button (↺). */
class AlertTextScreen(
    private val parent: Screen?,
    private val heading: String,
    private val default: String,
    private val get: () -> String,
    private val set: (String) -> Unit,
) : Screen(Component.literal("ICE - $heading")) {

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    private val hitboxes = mutableListOf<Hitbox>()
    private var px = 0
    private var py = 0
    private var pw = 0
    private var ph = 0
    private val headerH = 22
    private var box: EditBox? = null

    override fun init() {
        val edit = EditBox(mc.font, 0, 0, 160, 14, Component.literal(heading))
        edit.setMaxLength(80)
        edit.setValue(get())
        edit.setResponder { text ->
            set(text)
            Config.save()
        }
        addWidget(edit)
        box = edit
    }

    private fun layout() {
        pw = (width - 20).coerceAtMost(320)
        ph = headerH + 8 + 20 + 14 + 34
        px = (width - pw) / 2
        py = (height - ph) / 2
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

    private fun drawWindow(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        layout()
        hitboxes.clear()
        val font = mc.font
        Theme.panel(context, px, py, px + pw, py + ph)
        Theme.header(context, px, py, px + pw, py + headerH)
        context.themed(font, "§b❄ §f§l$heading", px + 8, py + 7, -1, true)

        val x = px + 8
        val w = pw - 16
        var y = py + headerH + 8
        context.fill(x, y, x + w, y + 18, Theme.ROW)
        Theme.frame(context, x, y, x + w, y + 18)
        context.themed(font, "Text", x + 10, y + 5, Theme.TEXT, false)
        // Reset (↺) on the right, the text field left of it
        val rX2 = x + w - 6
        val rX1 = rX2 - 16
        val resetHover = mouseX in rX1 until rX2 && mouseY in y + 1 until y + 17
        context.fill(rX1, y + 1, rX2, y + 17, if (resetHover) Theme.CONTROL_HOVER else Theme.CONTROL)
        context.themed(font, "↺", rX1 + 8 - font.width("↺") / 2, y + 5, Theme.TEXT, false)
        hitboxes += Hitbox(rX1, y + 1, rX2, y + 17) {
            set(default)
            box?.setValue(default)
            Config.save()
        }
        box?.let { b ->
            val boxW = (w - 60).coerceAtMost(200)
            b.setX(rX1 - 4 - boxW)
            b.setY(y + 2)
            b.setWidth(boxW)
            b.extractRenderState(context, mouseX, mouseY, 0f)
        }
        y += 20
        // Preview with the colors
        // The alert itself in its real colors (not the window style's recolored ones: &b is aqua like in game)
        context.themed(font, "§7Preview: ", x + 4, y + 2, -1, false)
        context.text(font, get().replace(Regex("&([0-9a-fk-or])"), "§$1"), x + 4 + font.width("Preview: "), y + 2, -1, true)

        val by = py + ph - 26
        val hover = mouseX in x until x + w && mouseY in by until by + 18
        context.fill(x, by, x + w, by + 18, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        context.themed(font, "Done", x + w / 2 - font.width("Done") / 2, by + 5, Theme.TEXT, false)
        hitboxes += Hitbox(x, by, x + w, by + 18) { onClose() }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()
        for (hit in hitboxes.toList()) {
            if (mx in hit.x1 until hit.x2 && my in hit.y1 until hit.y2) {
                hit.onClick()
                return true
            }
        }
        if (mx < px || mx >= px + pw || my < py || my >= py + ph) {
            onClose()
            return true
        }
        return super.mouseClicked(event, doubled)
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        Config.save()
        mc.gui.setScreen(parent)
    }
}
