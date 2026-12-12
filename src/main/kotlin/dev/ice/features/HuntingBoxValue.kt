package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.HuntingBoxValueConfig
import dev.ice.config.Position
import dev.ice.data.NeuItems
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.render.InventoryHud
import dev.ice.utils.ItemIcons
import dev.ice.utils.addSeparators
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents

/**
 * Inventory -> Hunting Box Value (SkyHanni HuntingBoxValue): while a Hunting Box page is open, the shards on it
 * ("Owned: 12 Shards" in the lore) are listed next to it with their Bazaar value, plus the page total.
 * Sorted by price (default) or amount, switched by clicking the display.
 */
object HuntingBoxValue : HudFeature, InventoryHud.Overlay {
    private val config: HuntingBoxValueConfig get() = Config.inventory.huntingBox

    override val label = "Hunting Box Value"
    override val position: Position get() = config.position
    override val defaultPosition get() = HuntingBoxValueConfig.DEFAULT_POSITION
    override val perfLabel = "hunting box value"

    override fun isEnabled() = config.enabled

    override fun shownInEditor() = config.enabled

    /** Only drawn on top of the Hunting Box. */
    override fun lines(): List<HudLine> = emptyList()

    override fun previewLines() = listOf(
        HudLine("§e§lHunting Box Value §7(page 1/2)"),
        HudLine("§9Bogged Shard§7: §e28 §7(§6312k§7)"),
        HudLine("§aStridersurfer Shard§7: §e4 §7(§628k§7)"),
        HudLine("§7Shards: §a32"),
        HudLine("§eTotal price: §6340k"),
        HudLine("§7Sort: §b§l[Price] §8| §7Amount"),
    )

    /** SkyHanni huntingBoxPattern: "Hunting Box", "(1/2) Hunting Box". */
    private val title = Regex("^(?:\\((?<page>\\d+/\\d+)\\) )?Hunting Box$")
    private val owned = Regex("Owned: ([\\d,]+) Shards?")

    private class Shard(val name: String, val id: String, val amount: Long, val color: String)

    /** Shards in slots 9..44 except the side columns (SkyHanni isValidSlotNumber). */
    private fun readShards(screen: AbstractContainerScreen<*>): List<Shard> {
        val slots = screen.menu.slots
        val result = ArrayList<Shard>()
        for (i in 9..44) {
            if (i % 9 == 0 || i % 9 == 8) continue
            val stack = slots.getOrNull(i)?.item ?: continue
            if (stack.isEmpty) continue
            val lore = stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() }.orEmpty()
            val amount = lore.firstNotNullOfOrNull { owned.find(it) }?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: continue
            if (amount <= 0) continue
            val raw = SkyBlockData.stripColor(stack.hoverName.string).trim()
            val base = raw.removeSuffix(" Shards").removeSuffix(" Shard").trim()
            val itemId = SkyBlockData.skyBlockId(stack)
            val id = itemId?.takeIf { it.startsWith("SHARD_") }
                ?: NeuItems.shardBazaarId(base)
                ?: PriceData.idForName("$base Shard")
            val color = DungeonProfitTracker.colorOf(stack.hoverName)
            result += Shard("$base Shard", id, amount, color)
        }
        return result
    }

    private fun fmt(value: Double) = PestProfitTracker.shortFormat(value)

    override fun inventoryDisplay(screen: AbstractContainerScreen<*>): InventoryHud.Display? {
        if (!config.enabled) return null
        val m = title.matchEntire(SkyBlockData.stripColor(screen.title.string).trim()) ?: return null
        PriceData.tick()

        class Row(val shard: Shard, val value: Double?)
        val rows = readShards(screen).map { Row(it, PriceData.price(it.id, config.priceSource)?.times(it.amount)) }
            .let { list -> if (config.sortByAmount) list.sortedByDescending { it.shard.amount } else list.sortedByDescending { it.value ?: 0.0 } }

        val lines = ArrayList<HudLine>()
        val page = m.groups["page"]?.value?.let { " §7(page $it)" }.orEmpty()
        lines += HudLine("§e§lHunting Box Value$page")
        val max = config.maxItemLines.coerceIn(1, 60)
        for (row in rows.take(max)) {
            val price = row.value?.let { " §7(§6${fmt(it)}§7)" } ?: " §7(§8?§7)"
            lines += HudLine("${row.shard.color}${row.shard.name}§7: §e${row.shard.amount.addSeparators()}$price", smallIcon = ItemIcons.forItem(row.shard.name, null))
        }
        if (rows.size > max) lines += HudLine("§8+${rows.size - max} more")
        if (rows.isEmpty()) lines += HudLine("§7No shards on this page")
        lines += HudLine("§7Shards: §a${rows.sumOf { it.shard.amount }.addSeparators()}")
        lines += HudLine("§eTotal price: §6${fmt(rows.sumOf { it.value ?: 0.0 })}")

        val prefix = "§7Sort: "
        val price = if (!config.sortByAmount) "§b§l[Price]" else "§7Price"
        val amount = if (config.sortByAmount) "§b§l[Amount]" else "§7Amount"
        lines += HudLine("$prefix$price §8| $amount")
        val sortLine = lines.size - 1
        return InventoryHud.Display(
            lines,
            listOf(
                InventoryHud.Button(sortLine, prefix, price) { setSort(false) },
                InventoryHud.Button(sortLine, "$prefix$price §8| ", amount) { setSort(true) },
            ),
        )
    }

    private fun setSort(byAmount: Boolean) {
        config.sortByAmount = byAmount
        Config.save()
    }
}
