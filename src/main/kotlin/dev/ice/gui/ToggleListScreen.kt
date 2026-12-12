package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/** Small settings window opened by a gear: a list of switches (same look as the Block Kismet Feather window). */
class ToggleListScreen(
    private val parent: Screen?,
    private val heading: String,
    private val allToggles: List<Toggle>,
    /** A search field at the top (long lists like the sea creatures); matches the label without colors. */
    private val searchable: Boolean = false,
) : Screen(Component.literal("ICE - $heading")) {

    private var search: net.minecraft.client.gui.components.EditBox? = null
    private val searchH get() = if (searchable) 20 else 0

    private val toggles: List<Toggle>
        get() {
            val query = search?.value?.trim()?.lowercase().orEmpty()
            if (query.isEmpty()) return allToggles
            return allToggles.filter { dev.ice.data.SkyBlockData.stripColor(it.label).lowercase().contains(query) }
        }

    override fun init() {
        if (!searchable) return
        val box = net.minecraft.client.gui.components.EditBox(mc.font, 0, 0, 120, 14, Component.literal("Search"))
        box.setMaxLength(40)
        box.setHint(Component.literal("§7Search..."))
        box.setValue(search?.value.orEmpty())
        box.setResponder { scroll = 0 }
        addWidget(box)
        search = box
        setInitialFocus(box)
    }

    class Toggle(val label: String, val get: () -> Boolean, val set: (Boolean) -> Unit)

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    private val hitboxes = mutableListOf<Hitbox>()
    private var px = 0
    private var py = 0
    private var pw = 0
    private var ph = 0
    private val headerH = 22
    private var scroll = 0

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * 20).toInt()).coerceAtLeast(0)
        return true
    }

    private fun layout() {
        pw = (width - 20).coerceAtMost(320)
        ph = (headerH + 8 + searchH + allToggles.size * 20 + 34).coerceAtMost(height - 20)
        px = (width - pw) / 2
        py = (height - ph) / 2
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
            drawWindow(context, mouseX, mouseY)
        } finally {
            openAnim.end(context, px, py, px + pw, py + ph)
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun drawWindow(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        layout()
        hitboxes.clear()
        val font = mc.font

        Theme.panel(context, px, py, px + pw, py + ph)
        Theme.header(context, px, py, px + pw, py + headerH)
        context.themed(font, "§b❄ §f§l$heading", px + 8, py + 7, -1, true)

        val x = px + 8
        val w = pw - 16
        // Scrollable list (long lists like Chat Commands don't fit on small screens)
        search?.let { box ->
            box.setX(x)
            box.setY(py + headerH + 6)
            box.setWidth(w)
            box.extractRenderState(context, mouseX, mouseY, 0f)
        }
        val top = py + headerH + 8 + searchH
        val bottom = py + ph - 32
        val maxScroll = (toggles.size * 20 - (bottom - top)).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)
        context.enableScissor(px, top, px + pw, bottom)
        var y = top - scroll
        for (toggle in toggles) {
            if (y + 18 < top || y > bottom) { y += 20; continue }
            val hover = mouseX in x until x + w && mouseY in y until y + 18 && mouseY in top until bottom
            context.fill(x, y, x + w, y + 18, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(context, x, y, x + w, y + 18)
            context.themed(font, toggle.label, x + 10, y + 5, Theme.TEXT, false)
            val on = toggle.get()
            val sx2 = x + w - 6
            val sx1 = sx2 - 26
            Anim.switch(context, sx1, y + 4, on, "$heading/${toggle.label}")
            if (y >= top && y + 18 <= bottom) hitboxes += Hitbox(x, y, x + w, y + 18) {
                toggle.set(!toggle.get())
                Config.save()
            }
            y += 20
        }
        context.disableScissor()

        val by = py + ph - 26
        val hover = mouseX in x until x + w && mouseY in by until by + 18
        context.fill(x, by, x + w, by + 18, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        context.themed(font, "Done", x + w / 2 - font.width("Done") / 2, by + 5, Theme.TEXT, false)
        hitboxes += Hitbox(x, by, x + w, by + 18) { onClose() }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()
        for (box in hitboxes.toList()) {
            if (mx in box.x1 until box.x2 && my in box.y1 until box.y2) {
                box.onClick()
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
