package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.CustomColor
import dev.ice.config.HitboxSetting
import dev.ice.config.HitboxStyle
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component

/** Compact settings of one Mob Finder entry: colors, box style, texts. */
class FinderSettingsScreen(parent: Screen?, private val heading: String, private val items: List<Item>) :
    SoundBaseScreen("ICE - $heading", parent) {

    sealed class Item(val label: String) {
        class Color(label: String, val color: () -> CustomColor) : Item(label)
        class Style(label: String, val setting: () -> HitboxSetting) : Item(label)
        class Switch(label: String, val get: () -> Boolean, val set: (Boolean) -> Unit) : Item(label)
        class Text(label: String, val get: () -> String, val set: (String) -> Unit) : Item(label)
    }

    private val boxes = HashMap<Item.Text, EditBox>()

    override fun init() {
        boxes.clear()
        for (item in items) if (item is Item.Text) {
            boxes[item] = EditBox(mc.font, 0, 0, 120, 14, Component.literal(item.label)).also { b ->
                b.setMaxLength(60)
                b.setValue(item.get())
                b.setResponder { item.set(it) }
                addWidget(b)
            }
        }
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        val rowH = 20
        panel(context, heading, maxW = 300, maxH = 28 + items.size * rowH + 34)
        val font = mc.font
        val x1 = px + 8
        val x2 = px + pw - 8
        var y = py + 28
        for (item in items) {
            val hover = inside(mouseX, mouseY, x1, y, x2, y + rowH - 2)
            context.fill(x1, y, x2, y + rowH - 2, if (hover) Theme.CONTROL_HOVER else Theme.ROW)
            Theme.frame(context, x1, y, x2, y + rowH - 2)
            context.themed(font, item.label, x1 + 6, y + 5, Theme.TEXT, false)
            when (item) {
                is Item.Color -> {
                    val c = item.color()
                    val sx2 = x2 - 6
                    val sx1 = sx2 - 30
                    context.fill(sx1 - 1, y + 3, sx2 + 1, y + 15, if (hover) Theme.ACCENT else Theme.FIELD_BORDER)
                    context.fill(sx1, y + 4, sx2, y + 14, 0xFF666666.toInt())
                    context.fill(sx1, y + 4, sx2, y + 14, c.current())
                    hitboxes += Hitbox(x1, y, x2, y + rowH - 2) { mc.gui.setScreen(ColorPickerScreen(this, item.label, c)) }
                }
                is Item.Style -> {
                    val s = item.setting()
                    val text = "§f${s.style.displayName} §7▸"
                    context.themed(font, text, x2 - 6 - font.width(text), y + 5, -1, false)
                    hitboxes += Hitbox(x1, y, x2, y + rowH - 2) {
                        val styles = HitboxStyle.entries
                        s.style = styles[(styles.indexOf(s.style) + 1).mod(styles.size)]
                    }
                }
                is Item.Switch -> {
                    val on = item.get()
                    val sx2 = x2 - 6
                    val sx1 = sx2 - 24
                    context.fill(sx1, y + 4, sx2, y + 14, if (on) Theme.ACCENT else Theme.CONTROL)
                    Theme.frame(context, sx1, y + 4, sx2, y + 14)
                    val knob = if (on) sx2 - 9 else sx1 + 1
                    context.fill(knob, y + 5, knob + 8, y + 13, if (on) -1 else 0xFF888888.toInt())
                    hitboxes += Hitbox(x1, y, x2, y + rowH - 2) { item.set(!item.get()) }
                }
                is Item.Text -> {
                    boxes[item]?.let { b ->
                        val bw = (x2 - x1) / 2
                        b.setX(x2 - 6 - bw); b.setY(y + 2); b.setWidth(bw)
                        b.extractRenderState(context, mouseX, mouseY, delta)
                    }
                }
            }
            y += rowH
        }
        footer(context, mouseX, mouseY, "Done" to { onClose() })
    }
}
