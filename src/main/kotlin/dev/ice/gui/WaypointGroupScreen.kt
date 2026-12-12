package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.CustomColor
import dev.ice.config.Waypoint
import dev.ice.config.WaypointGroup
import dev.ice.data.SkyBlockData
import dev.ice.data.WaypointIO
import dev.ice.features.OrderedWaypoints
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.IdentityHashMap

/** Ordered Waypoints: one group - its settings and its waypoints (name / X / Y / Z, on/off, color, delete). */
class WaypointGroupScreen(parent: Screen?, private val group: WaypointGroup) : SoundBaseScreen("ICE - Waypoints", parent) {
    private class Row(val name: EditBox, val x: EditBox, val y: EditBox, val z: EditBox)

    private var nameBox: EditBox? = null
    private var islandBox: EditBox? = null
    private val rows = IdentityHashMap<Waypoint, Row>()
    private var confirmDelete = false
    private var status = ""
    private var statusAt = 0L
    /** Waypoint whose color is open in the picker: the picked color is copied into it. */
    private var colorEdit: Pair<Waypoint, CustomColor>? = null

    override fun init() {
        rows.clear()
        nameBox = EditBox(mc.font, 0, 0, 100, 14, Component.literal("Name")).also { b ->
            b.setMaxLength(40)
            b.setHint(Component.literal("§8Group name"))
            b.setValue(group.name)
            b.setResponder { group.name = it.ifBlank { "Group" } }
            addWidget(b)
        }
        islandBox = EditBox(mc.font, 0, 0, 100, 14, Component.literal("Island")).also { b ->
            b.setMaxLength(40)
            b.setHint(Component.literal("§8Empty = every island"))
            b.setValue(group.island)
            b.setResponder { group.island = it.trim() }
            addWidget(b)
        }
    }

    private fun numberBox(value: Int, set: (Int) -> Unit) = EditBox(mc.font, 0, 0, 40, 14, Component.literal("")).also { b ->
        b.setMaxLength(9)
        b.setValue(value.toString())
        b.setResponder { s -> s.toIntOrNull()?.let(set) }
        addWidget(b)
    }

    private fun rowFor(w: Waypoint): Row = rows.getOrPut(w) {
        val name = EditBox(mc.font, 0, 0, 80, 14, Component.literal("Name")).also { b ->
            b.setMaxLength(40)
            b.setHint(Component.literal("§8Name"))
            b.setValue(w.name)
            b.setResponder { w.name = it }
            addWidget(b)
        }
        Row(name, numberBox(w.x) { w.x = it }, numberBox(w.y) { w.y = it }, numberBox(w.z) { w.z = it })
    }

    private fun dropRow(w: Waypoint) {
        rows.remove(w)?.let { r -> listOf(r.name, r.x, r.y, r.z).forEach { removeWidget(it) } }
    }

    private fun say(text: String) {
        status = text
        statusAt = System.currentTimeMillis()
    }

    private fun swatch(context: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, color: Int, mx: Int, my: Int) {
        val hover = inside(mx, my, x1, y1, x2, y2)
        context.fill(x1 - 1, y1 - 1, x2 + 1, y2 + 1, if (hover) Theme.ACCENT else Theme.FIELD_BORDER)
        context.fill(x1, y1, x2, y2, 0xFF666666.toInt())
        context.fill(x1, y1, x2, y2, color)
    }

    private fun onOff(on: Boolean) = if (on) "§aON" else "§cOFF"

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        colorEdit?.let { (w, holder) -> w.color = holder.argb }
        panel(context, "Waypoint group: ${group.name}", maxW = 470, maxH = 340)
        val font = mc.font
        val x1 = px + 8
        val x2 = px + pw - 8
        var y = py + 28

        // Name / island
        context.themed(font, "§7Name", x1, y + 3, -1, false)
        val half = (x2 - x1) / 2
        nameBox?.let { b -> b.setX(x1 + 34); b.setY(y); b.setWidth(half - 40); b.extractRenderState(context, mouseX, mouseY, delta) }
        context.themed(font, "§7Island", x1 + half, y + 3, -1, false)
        islandBox?.let { b -> b.setX(x1 + half + 38); b.setY(y); b.setWidth(half - 38 - 46); b.extractRenderState(context, mouseX, mouseY, delta) }
        button(context, "Here", x2 - 42, y - 1, x2, y + 15, mouseX, mouseY) {
            val island = SkyBlockData.currentIsland ?: ""
            group.island = island
            islandBox?.setValue(island)
        }
        y += 20

        // Switches
        val bw = (x2 - x1 - 18) / 4
        button(context, "Ordered: ${onOff(group.ordered)}", x1, y, x1 + bw, y + 16, mouseX, mouseY) { group.ordered = !group.ordered }
        button(context, "Enabled: ${onOff(group.enabled)}", x1 + (bw + 6), y, x1 + 2 * bw + 6, y + 16, mouseX, mouseY) { group.enabled = !group.enabled }
        button(context, "Own color: ${onOff(group.color != null)}", x1 + 2 * (bw + 6), y, x1 + 3 * bw + 12, y + 16, mouseX, mouseY) {
            group.color = if (group.color == null) CustomColor(Config.data.waypoints.color.argb) else null
        }
        val gc = group.color
        if (gc != null) {
            val sx1 = x1 + 3 * (bw + 6)
            swatch(context, sx1, y + 2, sx1 + 30, y + 14, gc.current(), mouseX, mouseY)
            hitboxes += Hitbox(sx1, y + 2, sx1 + 30, y + 14) { mc.gui.setScreen(ColorPickerScreen(this, "Group color", gc)) }
        } else {
            context.themed(font, "§8per point", x1 + 3 * (bw + 6) + 2, y + 4, -1, false)
        }
        y += 20

        // Route controls (ordered groups)
        if (group.ordered) {
            val cw = 60
            button(context, "◀ Prev", x1, y, x1 + cw, y + 16, mouseX, mouseY) { OrderedWaypoints.previous(group) }
            button(context, "Next ▶", x1 + cw + 6, y, x1 + 2 * cw + 6, y + 16, mouseX, mouseY) { OrderedWaypoints.next(group) }
            button(context, "Reset", x1 + 2 * (cw + 6), y, x1 + 3 * cw + 12, y + 16, mouseX, mouseY) { OrderedWaypoints.reset(group) }
            val cur = group.waypoints.getOrNull(group.currentIndex)
            context.themed(font, "§7Current: §f${if (cur == null) "-" else "#${group.currentIndex + 1} ${cur.name}"}", x1 + 3 * (cw + 6) + 6, y + 4, -1, false)
            y += 20
        }

        // Column titles
        val numW = 42
        val nameX = x1 + 22
        val nameW = (x2 - x1) - 22 - 3 * (numW + 4) - 14 - 24 - 20 - 18
        val xX = nameX + nameW + 4
        context.themed(font, "§8#", x1 + 2, y, -1, false)
        context.themed(font, "§8Name", nameX + 2, y, -1, false)
        context.themed(font, "§8X", xX + 2, y, -1, false)
        context.themed(font, "§8Y", xX + numW + 6, y, -1, false)
        context.themed(font, "§8Z", xX + 2 * (numW + 4) + 2, y, -1, false)
        y += 11

        // Waypoints list
        val top = y
        val bottom = py + ph - 46
        val clip = top..bottom
        context.enableScissor(px + 4, top, px + pw - 4, bottom)
        var ry = top - scroll
        if (group.waypoints.isEmpty()) {
            context.themed(font, "§8No waypoints yet - stand on a block and press \"+ Add here\".", x1 + 2, ry + 4, -1, false)
        }
        for ((index, w) in group.waypoints.toList().withIndex()) {
            val r = rowFor(w)
            val visible = ry >= top && ry + 16 <= bottom
            val isCurrent = group.ordered && index == group.currentIndex
            context.fill(x1, ry, x2, ry + 17, if (isCurrent) Theme.CONTROL_HOVER else Theme.ROW)
            context.themed(font, "${if (isCurrent) "§e" else "§7"}${index + 1}", x1 + 4, ry + 5, -1, false)
            var bx = nameX
            fun place(b: EditBox, width: Int) {
                b.setX(bx); b.setY(ry + 2); b.setWidth(width)
                b.setVisible(visible)
                if (!visible) b.setFocused(false)
                b.extractRenderState(context, mouseX, mouseY, delta)
                bx += width + 4
            }
            place(r.name, nameW)
            place(r.x, numW)
            place(r.y, numW)
            place(r.z, numW)
            // on / off
            val cx = bx + 2
            val clipOk = mouseY in clip
            context.fill(cx, ry + 4, cx + 10, ry + 14, Theme.FIELD_BORDER)
            context.fill(cx + 1, ry + 5, cx + 9, ry + 13, Theme.CONTROL)
            if (w.enabled) context.fill(cx + 3, ry + 7, cx + 7, ry + 11, Theme.ACCENT)
            if (visible && clipOk) hitboxes += Hitbox(cx - 1, ry + 2, cx + 11, ry + 16) { w.enabled = !w.enabled }
            // color
            val sx = cx + 16
            val shown = group.color?.current() ?: w.color
            swatch(context, sx, ry + 4, sx + 20, ry + 13, shown, mouseX, mouseY)
            if (visible && clipOk) hitboxes += Hitbox(sx, ry + 3, sx + 20, ry + 14) {
                val holder = CustomColor(w.color)
                colorEdit = w to holder
                mc.gui.setScreen(ColorPickerScreen(this, "Waypoint color", holder))
            }
            // up / delete
            val ux = sx + 24
            button(context, "▲", ux, ry + 1, ux + 14, ry + 16, mouseX, mouseY, clip) {
                val i = group.waypoints.indexOf(w)
                if (i > 0) { group.waypoints.removeAt(i); group.waypoints.add(i - 1, w) }
            }
            button(context, "§c✕", x2 - 16, ry + 1, x2, ry + 16, mouseX, mouseY, clip) {
                group.waypoints.remove(w)
                if (group.currentIndex >= group.waypoints.size) group.currentIndex = 0
                dropRow(w)
            }
            ry += 19
        }
        context.disableScissor()
        // EditBoxes of removed waypoints
        rows.keys.filter { it !in group.waypoints }.forEach { dropRow(it) }
        maxScroll = (group.waypoints.size * 19 - (bottom - top)).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)

        if (status.isNotEmpty() && System.currentTimeMillis() - statusAt < 4000) {
            context.themed(font, status, x1, bottom + 4, -1, false)
        }

        footer(
            context, mouseX, mouseY,
            "§a+ Add here" to {
                val w = OrderedWaypoints.addHere(group)
                say(if (w == null) "§cJoin a world first" else "§aAdded ${w.name} at ${w.x}, ${w.y}, ${w.z}")
                scroll = maxScroll + 19
            },
            "Export (Skyblocker)" to {
                mc.keyboardHandler.setClipboard(WaypointIO.serialize(listOf(group), WaypointIO.Format.SKYBLOCKER))
                say("§aCopied ${group.waypoints.size} waypoints to the clipboard")
            },
            (if (confirmDelete) "§cSure? Delete" else "§c✕ Delete group") to {
                if (!confirmDelete) {
                    confirmDelete = true
                } else {
                    Config.data.waypoints.groups.remove(group)
                    onClose()
                }
            },
            "Done" to { onClose() },
        )
    }
}
