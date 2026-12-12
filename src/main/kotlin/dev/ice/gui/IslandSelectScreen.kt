package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.CommandKeybind
import dev.ice.config.Config
import dev.ice.data.Islands
import dev.ice.data.SkyBlockData
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/** Выбор островов для командного бинда. Ничего не выбрано — бинд работает на всех островах. */
class IslandSelectScreen(
    private val parent: Screen?,
    private val islands: MutableList<String>,
    private val heading: String = "Keybind islands",
) : Screen(Component.literal("ICE - Islands")) {

    constructor(parent: Screen?, entry: CommandKeybind) : this(parent, entry.islands)

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    private val hitboxes = mutableListOf<Hitbox>()
    private var scroll = 0
    private var contentHeight = 0

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        // Transparent style: the game behind is blurred (the dimming stays the same in every style)
        if (Theme.blur) runCatching { extractBlurredBackground(context) }
        context.fill(0, 0, width, height, Theme.BACKDROP)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        val font = mc.font

        val panelW = (width - 20).coerceAtMost(260)
        val panelH = (height - 20).coerceAtMost(300)
        val px = (width - panelW) / 2
        val py = (height - panelH) / 2
        Theme.panel(context, px, py, px + panelW, py + panelH)
        Theme.header(context, px, py, px + panelW, py + 22)
        context.themed(font, "§b❄ §f§l$heading", px + 8, py + 7, -1, true)

        val current = SkyBlockData.currentIsland
        context.themed(font, "§7Current: §f${current ?: "unknown"}", px + 8, py + 27, -1, false)

        // Кнопка "None (все острова)"
        val allY = py + 40
        val allSelected = islands.isEmpty()
        drawRow(context, "None - everywhere", allSelected, px + 6, allY, panelW - 12, mouseX, mouseY)
        hitboxes += Hitbox(px + 6, allY, px + panelW - 6, allY + 16) {
            islands.clear()
            Config.save()
        }

        // Список островов с прокруткой
        val listTop = allY + 22
        val listBottom = py + panelH - 30
        context.enableScissor(px + 6, listTop, px + panelW - 6, listBottom)
        var y = listTop - scroll
        for (island in Islands.all) {
            val selected = islands.any { it.equals(island, true) }
            val label = if (island.equals(current, true)) "$island §b(you are here)" else island
            drawRow(context, label, selected, px + 6, y, panelW - 12, mouseX, mouseY)
            if (y + 16 > listTop && y < listBottom) {
                val rowY = y
                hitboxes += Hitbox(px + 6, maxOf(rowY, listTop), px + panelW - 6, minOf(rowY + 16, listBottom)) {
                    if (selected) islands.removeIf { it.equals(island, true) } else islands.add(island)
                    Config.save()
                }
            }
            y += 18
        }
        contentHeight = Islands.all.size * 18
        context.disableScissor()

        // Готово
        val doneY = py + panelH - 24
        val hover = mouseX in (px + 6) until (px + panelW - 6) && mouseY in doneY until (doneY + 18)
        context.fill(px + 6, doneY, px + panelW - 6, doneY + 18, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        val done = "Done"
        context.themed(font, done, px + panelW / 2 - font.width(done) / 2, doneY + 5, -1, false)
        hitboxes += Hitbox(px + 6, doneY, px + panelW - 6, doneY + 18) { onClose() }

        maxScroll = (contentHeight - (listBottom - listTop)).coerceAtLeast(0)
    }

    private var maxScroll = 0

    private fun drawRow(context: GuiGraphicsExtractor, text: String, selected: Boolean, x: Int, y: Int, w: Int, mx: Int, my: Int) {
        val hover = mx in x until (x + w) && my in y until (y + 16)
        context.fill(x, y, x + w, y + 16, if (hover) Theme.ROW_HOVER else Theme.ROW)
        Theme.frame(context, x, y, x + w, y + 16)
        // чекбокс
        context.fill(x + 4, y + 3, x + 14, y + 13, Theme.FIELD_BORDER)
        if (selected) context.fill(x + 6, y + 5, x + 12, y + 11, Theme.SWITCH_ON)
        context.themed(mc.font, text, x + 20, y + 4, Theme.TEXT, false)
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
        return super.mouseClicked(event, doubled)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * 18).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        Config.save()
        mc.gui.setScreen(parent)
    }
}
