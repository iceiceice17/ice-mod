package dev.ice.features

import dev.ice.config.Config
import dev.ice.data.AuctionData
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.utils.KeyUtils
import dev.ice.utils.addSeparators
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.Locale

/** Inventory -> Price Tooltip: Lowest BIN, Bazaar buy order / sell offer and NPC price under the item (Shift = whole stack, or the amount stored when a sack is open). */
object PriceTooltip {
    private val config get() = Config.inventory.priceTooltip

    fun apply(stack: ItemStack, lines: MutableList<Component>) {
        if (!config.enabled || stack.isEmpty) return
        if (!PriceData.hasPrices && !AuctionData.hasPrices) return
        val id = itemId(stack) ?: return
        val amount = if (KeyUtils.shiftHeld()) maxOf(stack.count.toLong(), sackAmount(lines)).coerceAtLeast(1) else 1L
        if (config.showLowestBin) add(lines, "Lowest BIN", AuctionData.lowestBin(id), amount)
        if (config.showBazaarBuy) add(lines, "Bazaar buy order", PriceData.bazaarPrice(id, PriceData.Source.INSTANT_SELL), amount)
        if (config.showBazaarSell) add(lines, "Bazaar sell offer", PriceData.bazaarPrice(id, PriceData.Source.SELL_OFFER), amount)
        if (config.showNpc) add(lines, "NPC", PriceData.npcPrice(id), amount)
    }

    /** Same as Sack Display's: "Mining Sack", "Enchanted Agronomy Sack", "Runes Sack"... */
    private val sackTitle = Regex("^(?:.* Sack|Enchanted .* Sack)$")
    private val storedPattern = Regex("^\\s*Stored: ([\\d.,]+[kKmMbB]?)/")

    /**
     * Shift in an open sack: the amount stored in the sack, read from the hovered item's own "Stored: 1,234/2,240"
     * lore line (independent of Sack Display, works with it turned off). 0 outside a sack.
     */
    private fun sackAmount(lines: List<Component>): Long {
        val screen = dev.ice.Ice.mc.gui.screen() as? net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*> ?: return 0
        if (!sackTitle.matches(SkyBlockData.stripColor(screen.title.string).trim())) return 0
        for (line in lines) {
            val m = storedPattern.find(SkyBlockData.stripColor(line.string)) ?: continue
            return parseNumber(m.groupValues[1])
        }
        return 0
    }

    private fun parseNumber(text: String): Long {
        val t = text.replace(",", "").trim()
        val mult = when (t.lastOrNull()?.lowercaseChar()) { 'k' -> 1_000.0; 'm' -> 1_000_000.0; 'b' -> 1_000_000_000.0; else -> 1.0 }
        val num = (if (mult == 1.0) t else t.dropLast(1)).toDoubleOrNull() ?: return 0
        return Math.round(num * mult)
    }

    fun itemId(stack: ItemStack): String? {
        if (stack.item == Items.ENCHANTED_BOOK) bookId(stack)?.let { return it }
        SkyBlockData.skyBlockId(stack)?.takeIf { it.isNotEmpty() }?.let { return it }
        val name = SkyBlockData.stripColor(stack.hoverName.string).trim()
        if (name.isEmpty()) return null
        return PriceData.idForName(name).ifEmpty { null }
    }

    private fun bookId(stack: ItemStack): String? {
        val data = stack.get(DataComponents.CUSTOM_DATA) ?: return null
        val enchants = data.copyTag().getCompoundOrEmpty("enchantments")
        if (enchants.keySet().size != 1) return null
        val key = enchants.keySet().first()
        val level = enchants.getIntOr(key, 0)
        if (level <= 0 || key.isBlank()) return null
        return "ENCHANTMENT_" + key.uppercase(Locale.ROOT).replace(' ', '_').replace("'", "") + "_" + level
    }

    private fun add(lines: MutableList<Component>, label: String, unit: Double?, amount: Long) {
        if (unit == null || unit <= 0.0) return
        val text = if (amount > 1) "§6$label: §f${coins(unit * amount)} §8($amount × ${coins(unit)})" else "§6$label: §f${coins(unit)}"
        lines += Component.literal(text)
    }

    private fun coins(value: Double) = Math.round(value).addSeparators()
}
