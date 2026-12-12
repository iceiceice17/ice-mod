package dev.ice.features

import dev.ice.config.Config
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/** Item tooltips (MixinItemStack): Enchant Colors and Price Tooltip. */
object TooltipHook {
    @JvmStatic
    fun apply(stack: ItemStack, lines: List<Component>): List<Component> {
        val enchant = Config.inventory.enchantColors.enabled
        val prices = Config.inventory.priceTooltip.enabled
        if (!enchant && !prices) return lines
        val out = ArrayList(lines)
        if (enchant) runCatching { EnchantColors.apply(out) }
        if (prices) runCatching { PriceTooltip.apply(stack, out) }
        return out
    }
}
