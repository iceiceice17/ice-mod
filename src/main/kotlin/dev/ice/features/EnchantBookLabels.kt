package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.EnchantData
import dev.ice.data.ItemRarity
import dev.ice.data.SkyBlockData
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import org.joml.Matrix3x2f

/**
 * Inventory -> Enchant Book Labels: an abbreviation of the enchant (top left, small) and its level (bottom right)
 * on enchanted books in menus. Books are collected while items are drawn (MixinGuiGraphicsExtractor) and the
 * labels drawn on top afterwards, with the same transform and clipping.
 */
object EnchantBookLabels {
    private val config get() = Config.inventory.enchantBookLabels
    private const val ABBREV_SCALE = 0.75f
    private const val WHITE = -1
    private const val ULTIMATE = 0xFFFF55FF.toInt()
    private val loreEnchant = Regex("^([A-Za-z][A-Za-z '\\-]+?) ([IVXLCDM]+|\\d+)$")
    private val connectors = setOf("of", "the", "and", "to", "a", "an")
    private val nonLetters = Regex("[^A-Za-z]+")

    private class Drawn(val stack: ItemStack, val x: Int, val y: Int, val pose: Matrix3x2f, val clip: ScreenRectangle?)

    private val frame = ArrayList<Drawn>(64)
    private var frameGraphics: GuiGraphicsExtractor? = null

    fun abbreviate(name: String): String {
        val words = nonLetters.split(name).filter { it.isNotEmpty() }
        if (words.isEmpty()) return ""
        if (words.size == 1) return words[0].take(3).uppercase()
        val meaningful = words.filter { it.lowercase() !in connectors }.ifEmpty { words }
        return meaningful.take(3).joinToString("") { it.first().uppercaseChar().toString() }
    }

    private fun enchantOf(stack: ItemStack): Pair<String, Int>? {
        val data = stack.get(DataComponents.CUSTOM_DATA) ?: return null
        val enchants = data.copyTag().getCompoundOrEmpty("enchantments")
        if (enchants.keySet().size != 1) return null
        val key = enchants.keySet().first()
        val level = enchants.getIntOr(key, 0)
        return if (level > 0) key to level else null
    }

    private fun enchantFromLore(stack: ItemStack): Pair<String, Int>? {
        val lore = stack.get(DataComponents.LORE) ?: return null
        for (line in lore.lines()) {
            val match = loreEnchant.matchEntire(SkyBlockData.stripColor(line.string).trim()) ?: continue
            val level = EnchantColors.levelOf(match.groupValues[2])
            if (level <= 0) continue
            val info = EnchantData.info(match.groupValues[1]) ?: continue
            return info.loreName to level
        }
        return null
    }

    /** From MixinGuiGraphicsExtractor: every item drawn in a menu. */
    @JvmStatic
    fun collect(g: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int, clip: ScreenRectangle?) {
        if (!config.enabled || stack.isEmpty || stack.item != Items.ENCHANTED_BOOK || mc.gui.screen() == null) return
        if (g !== frameGraphics) {
            frame.clear()
            frameGraphics = g
        }
        val pose = g.pose()
        if (clip != null && !clip.overlaps(ScreenRectangle(x, y, 16, 16).transformMaxBounds(pose))) return
        frame += Drawn(stack, x, y, Matrix3x2f(pose), clip)
    }

    /** Labels of the books collected this frame, on top of everything drawn so far. */
    @JvmStatic
    fun drawCollected(g: GuiGraphicsExtractor) {
        if (g !== frameGraphics || frame.isEmpty()) return
        val drawn = ArrayList(frame)
        frame.clear()
        frameGraphics = null
        g.nextStratum()
        val pose = g.pose()
        for (d in drawn) {
            pose.pushMatrix()
            try {
                pose.identity()
                d.clip?.let { g.enableScissor(it.left(), it.top(), it.right(), it.bottom()) }
                try {
                    pose.set(d.pose)
                    drawLabel(g, d.stack, d.x, d.y)
                } finally {
                    if (d.clip != null) g.disableScissor()
                }
            } finally {
                pose.popMatrix()
            }
        }
    }

    private fun drawLabel(g: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int) {
        val (key, level) = enchantOf(stack) ?: enchantFromLore(stack) ?: return
        val info = EnchantData.infoByNbt(key) ?: EnchantData.info(key) ?: return
        val rarity = ItemRarity.of(stack)
        val color = if (info.ultimate) ULTIMATE else if (rarity == ItemRarity.NONE) WHITE else 0xFF000000.toInt() or rarity.color
        val font = mc.font
        val pose = g.pose()
        if (config.abbreviation) {
            var abbrev = abbreviate(info.loreName)
            while (abbrev.length > 1 && font.width(abbrev) * ABBREV_SCALE > 16f) abbrev = abbrev.dropLast(1)
            if (abbrev.isNotEmpty()) {
                pose.pushMatrix()
                try {
                    pose.translate(x.toFloat(), y.toFloat())
                    pose.scale(ABBREV_SCALE, ABBREV_SCALE)
                    g.text(font, abbrev, 0, 0, color, true)
                } finally {
                    pose.popMatrix()
                }
            }
        }
        if (config.showLevel) {
            val text = level.toString()
            g.text(font, text, x + 16 - font.width(text), y + 9, color, true)
        }
    }
}
