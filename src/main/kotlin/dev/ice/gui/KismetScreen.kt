package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.KismetItems
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * Item picker (Block Kismet Feather, Block Refusing Visitor Rewards): blocks as cards (Master Skulls, Master Stars, General, Armor, Weapons, Equipment,
 * M4, M5, M7); a block opens its items with a switch each; armor sets open their pieces.
 */
class KismetScreen(
    private val parent: Screen?,
    private val heading: String = "Block Kismet Feather",
    private val blocks: List<KismetItems.Group> = KismetItems.blocks,
    private val selectedSet: () -> MutableSet<String> = { Config.profitTrackers.dungeons.kismetItems },
) : Screen(Component.literal("ICE - $heading")) {

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    /** Visible part of the scrolled list: rows outside it can't be clicked. */
    private var viewTop = 0
    private var viewBottom = 0

    private fun addRow(x1: Int, y1: Int, x2: Int, y2: Int, onClick: () -> Unit) {
        if (y1 >= viewTop && y2 <= viewBottom) hitboxes += Hitbox(x1, y1, x2, y2, onClick)
    }

    private val hitboxes = mutableListOf<Hitbox>()
    /** Opened blocks (empty = the block cards). */
    private val path = ArrayDeque<KismetItems.Group>()
    /** Armor sets opened as a drop-down. */
    private val expanded = mutableSetOf<String>()
    private var scroll = 0
    private var contentHeight = 0

    private var px = 0
    private var py = 0
    private var pw = 0
    private var ph = 0
    private val headerH = 22

    private val selected: MutableSet<String> get() = selectedSet()

    private fun layout() {
        pw = (width - 20).coerceAtMost(420)
        ph = (height - 20).coerceAtMost(280)
        px = (width - pw) / 2
        py = (height - ph) / 2
    }

    private fun count(group: KismetItems.Group): Pair<Int, Int> {
        val items = group.items
        return items.count { it.name in selected } to items.size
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
        val title = if (path.isEmpty()) heading else path.joinToString(" §7› §f§l") { it.name }
        context.themed(font, "§b❄ §f§l$title", px + 8, py + 7, -1, true)

        val bottomY = py + ph - 26
        val top = py + headerH + 8
        val viewH = bottomY - 6 - top
        viewTop = top
        viewBottom = top + viewH

        context.enableScissor(px, top, px + pw, top + viewH)
        val endY = if (path.isEmpty()) drawBlocks(context, top - scroll, mouseX, mouseY) else drawGroup(context, path.last(), top - scroll, mouseX, mouseY)
        context.disableScissor()
        contentHeight = endY - (top - scroll)
        scroll = scroll.coerceIn(0, (contentHeight - viewH).coerceAtLeast(0))

        // Done: one level back (block -> blocks -> settings)
        button(context, "Done", px + 8, bottomY, px + pw - 8, mouseX, mouseY) { onClose() }
    }

    private fun button(g: GuiGraphicsExtractor, text: String, x1: Int, y: Int, x2: Int, mouseX: Int, mouseY: Int, onClick: () -> Unit) {
        val hover = mouseX in x1 until x2 && mouseY in y until y + 18
        g.fill(x1, y, x2, y + 18, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        g.themed(mc.font, text, (x1 + x2) / 2 - mc.font.width(text) / 2, y + 5, Theme.TEXT, false)
        hitboxes += Hitbox(x1, y, x2, y + 18, onClick)
    }

    private fun smallButton(g: GuiGraphicsExtractor, text: String, x1: Int, y: Int, x2: Int, mouseX: Int, mouseY: Int, onClick: () -> Unit) {
        val hover = mouseX in x1 until x2 && mouseY in y until y + 18
        g.fill(x1, y, x2, y + 18, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        g.themed(mc.font, text, (x1 + x2) / 2 - mc.font.width(text) / 2, y + 5, Theme.TEXT, false)
        addRow(x1, y, x2, y + 18, onClick)
    }

    /** Block cards, 3 per row. */
    private fun drawBlocks(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val cols = 3
        val gap = 8
        val cardW = (pw - 16 - gap * (cols - 1)) / cols
        val cardH = 40
        var bottom = top
        blocks.forEachIndexed { index, block ->
            val cx = px + 8 + (index % cols) * (cardW + gap)
            val cy = top + (index / cols) * (cardH + gap)
            val (on, total) = count(block)
            val hover = mouseX in cx until cx + cardW && mouseY in cy until cy + cardH
            g.fill(cx, cy, cx + cardW, cy + cardH, if (hover) Theme.SECTION_HOVER else Theme.SECTION)
            g.fill(cx, cy, cx + 2, cy + cardH, if (on > 0) Theme.ACCENT else Theme.ACCENT_DIM)
            g.themed(font, "§f§l${block.name}", cx + 10, cy + 8, -1, true)
            val color = when (on) {
                0 -> "§8"
                total -> "§a"
                else -> "§e"
            }
            g.themed(font, "$color$on/$total §7selected", cx + 10, cy + 24, -1, false)
            g.themed(font, "§7▶", cx + cardW - 14, cy + 16, -1, false)
            addRow(cx, cy, cx + cardW, cy + cardH) { path.addLast(block); scroll = 0 }
            bottom = cy + cardH
        }
        return bottom + 4
    }

    /** Items of a block: a switch per item, sets open their pieces; "All" / "None" for the block. */
    private fun drawGroup(g: GuiGraphicsExtractor, group: KismetItems.Group, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val x = px + 8
        val w = pw - 16
        var y = top

        // All / None
        val (on, total) = count(group)
        g.themed(font, "§7Selected: ${if (on == total) "§a" else if (on == 0) "§8" else "§e"}$on/$total", x + 2, y + 5, -1, false)
        val noneX2 = x + w
        val noneX1 = noneX2 - 44
        val allX2 = noneX1 - 4
        val allX1 = allX2 - 44
        smallButton(g, "All", allX1, y, allX2, mouseX, mouseY) { selected += group.items.map { it.name }; Config.save() }
        smallButton(g, "None", noneX1, y, noneX2, mouseX, mouseY) { selected -= group.items.map { it.name }.toSet(); Config.save() }
        y += 24

        // Armor sets open right below their row (drop-down) instead of a new page
        fun itemRow(item: KismetItems.Item, indent: Int) {
            val rx = x + indent
            val rw = w - indent
            val hover = mouseX in rx until rx + rw && mouseY in y until y + 18
            g.fill(rx, y, rx + rw, y + 18, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, rx, y, rx + rw, y + 18)
            g.themed(font, item.name, rx + 10, y + 5, Theme.TEXT, false)
            val isOn = item.name in selected
            val sx2 = rx + rw - 6
            val sx1 = sx2 - 26
            Anim.switch(g, sx1, y + 4, isOn, "kismet/${item.name}")
            addRow(rx, y, rx + rw, y + 18) {
                if (item.name in selected) selected -= item.name else selected += item.name
                Config.save()
            }
            y += 20
        }

        for (node in group.children) {
            when (node) {
                is KismetItems.Item -> itemRow(node, 0)
                is KismetItems.Group -> {
                    val open = node.name in expanded
                    val hover = mouseX in x until x + w && mouseY in y until y + 18
                    g.fill(x, y, x + w, y + 18, if (hover) Theme.SECTION_HOVER else Theme.SECTION)
                    g.fill(x, y, x + 2, y + 18, if (open) Theme.ACCENT else Theme.ACCENT_DIM)
                    g.themed(font, "§b${if (open) "▼" else "▶"} ${node.name}", x + 10, y + 5, -1, false)
                    val (gOn, gTotal) = count(node)
                    val text = "${if (gOn == gTotal) "§a" else if (gOn == 0) "§8" else "§e"}$gOn/$gTotal"
                    g.themed(font, text, x + w - 6 - font.width(text), y + 5, -1, false)
                    addRow(x, y, x + w, y + 18) { if (open) expanded -= node.name else expanded += node.name }
                    y += 20
                    if (open) {
                        for (child in node.items) itemRow(child, 14)
                    }
                }
            }
        }
        return y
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
            close()
            return true
        }
        return super.mouseClicked(event, doubled)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * 20).toInt()).coerceAtLeast(0)
        return true
    }

    override fun isPauseScreen() = false

    /** Done / Esc: back to the previous level, from the blocks back to the settings. */
    override fun onClose() {
        Config.save()
        if (path.isNotEmpty()) {
            path.removeLast()
            scroll = 0
            return
        }
        mc.gui.setScreen(parent)
    }

    /** Click outside the window: close it completely. */
    private fun close() {
        Config.save()
        mc.gui.setScreen(parent)
    }
}
