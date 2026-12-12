package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.ItemRarityStyle
import dev.ice.data.ItemRarity
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack

/** Inventory -> Item Rarity: the item's rarity color behind it in menus (and the hotbar). */
object ItemRarityHighlight {
    private val config get() = Config.inventory.itemRarity
    private val circle = Identifier.fromNamespaceAndPath("ice", "textures/gui/circle.png")

    fun drawSlot(g: GuiGraphicsExtractor, slot: Slot) {
        if (!config.enabled) return
        draw(g, slot.item, slot.x, slot.y)
    }

    fun drawHotbar(g: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int) {
        if (!config.enabled || !config.drawOnHotbar) return
        draw(g, stack, x, y)
    }

    private fun draw(g: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int) {
        if (stack.isEmpty) return
        val rarity = ItemRarity.of(stack)
        if (rarity == ItemRarity.NONE) return
        val rgb = if (config.hypixelColors) rarity.hypixelColor else rarity.color
        val alpha = config.opacity.coerceIn(1, 100) * 255 / 100
        val color = (alpha shl 24) or (rgb and 0xFFFFFF)
        when (config.style) {
            ItemRarityStyle.FILLED -> g.fill(x, y, x + 16, y + 16, color)
            ItemRarityStyle.OUTLINE -> border(g, x, y, color)
            ItemRarityStyle.FILLED_OUTLINE -> {
                g.fill(x, y, x + 16, y + 16, color)
                border(g, x, y, 0xFF000000.toInt() or (rgb and 0xFFFFFF))
            }
            ItemRarityStyle.CIRCLE -> g.blit(RenderPipelines.GUI_TEXTURED, circle, x, y, 0f, 0f, 16, 16, 16, 16, color)
        }
    }

    private fun border(g: GuiGraphicsExtractor, x: Int, y: Int, color: Int) {
        g.fill(x - 1, y - 1, x + 17, y, color)
        g.fill(x - 1, y + 16, x + 17, y + 17, color)
        g.fill(x - 1, y, x, y + 16, color)
        g.fill(x + 16, y, x + 17, y + 16, color)
    }
}
