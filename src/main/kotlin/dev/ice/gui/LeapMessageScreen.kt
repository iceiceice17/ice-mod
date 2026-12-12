package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.LeapPlayer
import dev.ice.features.LeapMessage
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import java.util.IdentityHashMap

/** Dungeons -> Custom Leap Message: the default message and an own message per player (nick -> UUID). */
class LeapMessageScreen(parent: Screen?) : SoundBaseScreen("ICE - Custom Leap Message", parent) {
    private class Row(val name: EditBox, val note: EditBox, val message: EditBox)

    private val config get() = Config.data.dungeons.leapMessage
    private var defaultBox: EditBox? = null
    private val rows = IdentityHashMap<LeapPlayer, Row>()
    /** Nick edited at: its UUID is looked up a moment after typing stops. */
    private val edited = IdentityHashMap<LeapPlayer, Long>()

    override fun init() {
        rows.clear()
        defaultBox = EditBox(mc.font, 0, 0, 200, 14, Component.literal("Default")).also { b ->
            b.setMaxLength(100)
            b.setHint(Component.literal("§8Empty = no message"))
            b.setValue(config.defaultMessage)
            b.setResponder { config.defaultMessage = it }
            addWidget(b)
        }
    }

    private fun rowFor(p: LeapPlayer): Row = rows.getOrPut(p) {
        val name = EditBox(mc.font, 0, 0, 90, 14, Component.literal("Nick")).also { b ->
            b.setMaxLength(16)
            b.setHint(Component.literal("§8Nick"))
            b.setValue(p.name)
            b.setResponder {
                if (it != p.name) {
                    p.name = it.trim()
                    p.uuid = ""
                    edited[p] = System.currentTimeMillis()
                }
            }
            addWidget(b)
        }
        val message = EditBox(mc.font, 0, 0, 150, 14, Component.literal("Message")).also { b ->
            b.setMaxLength(100)
            b.setHint(Component.literal("§8Empty = default message"))
            b.setValue(p.message)
            b.setResponder { p.message = it }
            addWidget(b)
        }
        val note = EditBox(mc.font, 0, 0, 80, 14, Component.literal("Note")).also { b ->
            b.setMaxLength(40)
            b.setHint(Component.literal("§8Note"))
            b.setValue(p.note)
            b.setResponder { p.note = it }
            addWidget(b)
        }
        Row(name, note, message)
    }

    private fun dropRow(p: LeapPlayer) {
        rows.remove(p)?.let { r -> removeWidget(r.name); removeWidget(r.note); removeWidget(r.message) }
        edited.remove(p)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        panel(context, "Custom Leap Message", maxW = 440, maxH = 300)
        val font = mc.font
        val x1 = px + 8
        val x2 = px + pw - 8
        var y = py + 28

        // UUID lookups for nicks that stopped changing
        val now = System.currentTimeMillis()
        edited.entries.filter { now - it.value > 700 }.forEach { (p, _) -> edited.remove(p); LeapMessage.resolve(p) }

        context.themed(font, "§7Default", x1, y + 3, -1, false)
        defaultBox?.let { b -> b.setX(x1 + 46); b.setY(y); b.setWidth(x2 - x1 - 46); b.extractRenderState(context, mouseX, mouseY, delta) }
        y += 18
        context.themed(font, "§8{name} = the player, {class} = their class. Sent to party chat in dungeons.", x1, y, -1, false)
        y += 14

        val top = y
        val bottom = py + ph - 32
        val clip = top..bottom
        context.enableScissor(px + 4, top, px + pw - 4, bottom)
        var ry = top - scroll
        if (config.players.isEmpty()) context.themed(font, "§8No players yet: \"+ Add player\".", x1 + 2, ry + 4, -1, false)
        val nameW = 92
        val statusW = 14
        val noteW = 84
        for (p in config.players.toList()) {
            val r = rowFor(p)
            val visible = ry >= top && ry + 16 <= bottom
            context.fill(x1, ry, x2, ry + 18, Theme.ROW)
            fun place(b: EditBox, x: Int, w: Int) {
                b.setX(x); b.setY(ry + 2); b.setWidth(w)
                b.setVisible(visible)
                if (!visible) b.setFocused(false)
                b.extractRenderState(context, mouseX, mouseY, delta)
            }
            place(r.name, x1 + 3, nameW)
            // Linked to a UUID?
            val status = when {
                p.name.isBlank() -> "§8-"
                p.uuid.isNotBlank() -> "§a✔"
                p in edited -> "§e…"
                else -> "§c?"
            }
            context.themed(font, status, x1 + 3 + nameW + 3, ry + 5, -1, false)
            val nx = x1 + 3 + nameW + statusW + 2
            place(r.note, nx, noteW)
            val mx = nx + noteW + 4
            place(r.message, mx, x2 - 22 - mx)
            button(context, "§c✕", x2 - 18, ry + 1, x2 - 2, ry + 17, mouseX, mouseY, clip) {
                config.players.remove(p)
                dropRow(p)
            }
            ry += 20
        }
        context.disableScissor()
        rows.keys.filter { it !in config.players }.forEach { dropRow(it) }
        maxScroll = (config.players.size * 20 - (bottom - top)).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)

        footer(
            context, mouseX, mouseY,
            "§a+ Add player" to {
                config.players.add(LeapPlayer())
                scroll = maxScroll + 20
            },
            "Done" to { onClose() },
        )
    }

    override fun onClose() {
        // Nicks typed just before closing
        edited.keys.toList().forEach { LeapMessage.resolve(it) }
        edited.clear()
        super.onClose()
    }
}
