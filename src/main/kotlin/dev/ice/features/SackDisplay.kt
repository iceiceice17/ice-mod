package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.Position
import dev.ice.config.SackDisplayConfig
import dev.ice.config.SackItem
import dev.ice.data.AuctionData
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.render.InventoryHud
import dev.ice.utils.ItemIcons
import dev.ice.utils.addSeparators
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.world.item.ItemStack
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen

/**
 * Inventory -> Sack Display (SkyHanni SackDisplay + SackApi).
 *  - Amounts are read when a sack is opened ("Stored: 1,234/2,240" in the lore; runes per level,
 *    gemstones per quality) and kept up to date by the "[Sacks] +N / -N" messages (hover text).
 *  - While a sack is open its items are listed next to it with their value (only inside a sack, not in
 *    /sacks itself). Sorted by price (default) or amount, switched by clicking the HUD.
 */
object SackDisplay : HudFeature, InventoryHud.Overlay {
    /** " III" at the end of a rune name (made once: this runs for every slot while the sack is open). */
    private val romanSuffix = Regex(" [IVX]+$")
    private val config: SackDisplayConfig get() = Config.inventory.sackDisplay

    override val label = "Sack Display"
    override val position: Position get() = config.position
    override val defaultPosition get() = SackDisplayConfig.DEFAULT_POSITION
    override val perfLabel = "sack display"

    override fun isEnabled() = config.enabled

    override fun shownInEditor() = config.enabled

    /** Only drawn on top of the sack menus. */
    override fun lines(): List<HudLine> = emptyList()

    override fun previewLines() = listOf(
        HudLine("§e§lSack Display §7(Mining Sack)"),
        HudLine("§fMithril§7: §e124,560 §7(§6520k§7)"),
        HudLine("§fGlacite§7: §e30,412 §7(§690k§7)"),
        HudLine("§eTotal price: §6610k"),
        HudLine("§7Sort: §b§l[Price] §8| §7Amount"),
    )

    private fun saved(): MutableMap<String, SackItem> = Config.data.sacks.getOrPut(PestTracker.profileId) { mutableMapOf() }

    // ---------------- Reading the sack menus ----------------

    /** SkyHanni sackPattern: "Mining Sack", "Enchanted Agronomy Sack", "Runes Sack", "Gemstones Sack"... */
    private val sackTitle = Regex("^(?:.* Sack|Enchanted .* Sack)$")
    private val storedPattern = Regex("^\\s*Stored: ([\\d.,]+[kKmMbB]?)/([\\d.,]+[kKmMbB]?)")
    private val runePattern = Regex("^\\s*(I{1,3}): ([\\d.,]+[kKmMbB]?)/([\\d.,]+[kKmMbB]?)")
    private val gemPattern = Regex("^\\s*(Rough|Flawed|Fine|Amount): ([\\d.,]+[kKmM]?)")
    private val gemName = Regex("^(?:\\S )?(?:(?:Rough|Flawed|Fine) )?(\\S+) Gemstones?$")

    private fun parseAmount(text: String): Long? {
        val clean = text.replace(",", "")
        val mult = when (clean.lastOrNull()?.lowercaseChar()) {
            'k' -> 1_000.0
            'm' -> 1_000_000.0
            'b' -> 1_000_000_000.0
            else -> 1.0
        }
        return clean.trimEnd('k', 'K', 'm', 'M', 'b', 'B').toDoubleOrNull()?.times(mult)?.toLong()
    }

    private fun lore(stack: ItemStack): List<String> =
        stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string) }.orEmpty()

    /** The items of the open sack (name -> item); also saved. */
    private fun readSack(screen: AbstractContainerScreen<*>, title: String): Map<String, SackItem> {
        val slots = screen.menu.slots
        val containerSlots = (slots.size - 36).coerceAtLeast(0)
        val result = LinkedHashMap<String, SackItem>()
        val gemSack = title == "Gemstones Sack"
        val runeSack = title == "Runes Sack"
        // Gemstones Sack with a quality filter shows "Amount: N" (filter item: "▶ Flawed")
        val gemFilter = if (gemSack) slots.getOrNull(41)?.item?.let { lore(it) }?.firstNotNullOfOrNull { line ->
            line.trim().takeIf { it.startsWith("▶ ") }?.removePrefix("▶ ")?.trim()
        } else null
        for (i in 0 until containerSlots) {
            val stack = slots[i].item ?: continue
            if (stack.isEmpty) continue
            val name = SkyBlockData.stripColor(stack.hoverName.string).trim()
            val lines = lore(stack)
            when {
                gemSack -> {
                    val gem = gemName.matchEntire(name)?.groupValues?.get(1) ?: continue
                    for (line in lines) {
                        val m = gemPattern.find(line) ?: continue
                        val quality = if (m.groupValues[1] == "Amount") gemFilter ?: continue else m.groupValues[1]
                        if (quality !in setOf("Rough", "Flawed", "Fine")) continue
                        val amount = parseAmount(m.groupValues[2]) ?: continue
                        result["$quality $gem Gemstone"] = SackItem("${quality.uppercase()}_${gem.uppercase()}_GEM", amount)
                    }
                }
                runeSack -> {
                    val base = SkyBlockData.skyBlockId(stack)?.substringBefore(';')
                    val baseName = name.replace(romanSuffix, "")
                    for (line in lines) {
                        val m = runePattern.find(line) ?: continue
                        val level = m.groupValues[1].length
                        val amount = parseAmount(m.groupValues[2]) ?: continue
                        val id = base?.let { "$it;$level" } ?: PriceData.idForName("$baseName ${m.groupValues[1]}")
                        result["$baseName ${m.groupValues[1]}"] = SackItem(id, amount)
                    }
                }
                else -> {
                    val m = lines.firstNotNullOfOrNull { storedPattern.find(it) } ?: continue
                    val amount = parseAmount(m.groupValues[1]) ?: continue
                    result[name] = SackItem(SkyBlockData.skyBlockId(stack) ?: PriceData.idForName(name), amount)
                }
            }
        }
        if (result.isNotEmpty()) {
            val saved = saved()
            var changed = false
            for ((name, item) in result) {
                val old = saved[name]
                if (old == null || old.amount != item.amount || old.id != item.id) {
                    saved[name] = item
                    changed = true
                }
            }
            if (changed) Config.save()
        }
        return result
    }

    // ---------------- "[Sacks]" messages ----------------

    /** SkyHanni sackChangePattern: " +64 Revenant Flesh (Slayer Sack)", " -11 Fish Bait (Bait Sack)". */
    private val changePattern = Regex(" *([+-][\\d,]+) (.+?) \\(([^)\\n]+)\\)")

    /** Called with the raw chat component (also when the message is hidden). */
    fun onChatComponent(message: Component) {
        if (!message.string.startsWith("[Sacks]")) return
        val parts = runCatching { message.toFlatList() }.getOrNull().orEmpty() + message
        val texts = parts.mapNotNull { (it.style.hoverEvent as? HoverEvent.ShowText)?.value()?.string?.let(SkyBlockData::stripColor) }
            .filter { it.trimStart().startsWith("Added") || it.trimStart().startsWith("Removed") }
            .distinct()
        if (texts.isEmpty()) return
        val saved = saved()
        val changes = HashMap<String, Long>()
        for (text in texts) for (m in changePattern.findAll(text)) {
            val delta = m.groupValues[1].replace(",", "").toLongOrNull() ?: continue
            changes.merge(m.groupValues[2].trim(), delta, Long::plus)
        }
        if (changes.isEmpty()) return
        for ((name, delta) in changes) {
            val item = saved.getOrPut(name) { SackItem(PriceData.idForName(name), 0L) }
            item.amount = (item.amount + delta).coerceAtLeast(0L)
        }
        Config.save()
    }

    // ---------------- Display ----------------

    private fun unitPrice(id: String): Double? {
        if (!PriceData.onBazaar(id)) AuctionData.lowestBin(id)?.let { return it }
        return PriceData.price(id, config.priceSource)
    }

    private fun fmt(value: Double) = PestProfitTracker.shortFormat(value)

    override fun inventoryDisplay(screen: AbstractContainerScreen<*>): InventoryHud.Display? {
        if (!config.enabled) return null
        val title = SkyBlockData.stripColor(screen.title.string).trim()
        val items: Map<String, SackItem>
        val heading: String
        when {
            // Only inside a sack (not in /sacks itself)
            sackTitle.matches(title) -> {
                items = readSack(screen, title)
                heading = title
            }
            else -> return null
        }
        AuctionData.tick()
        PriceData.tick()

        class Row(val name: String, val amount: Long, val value: Double)
        val rows = items.filter { it.value.amount > 0 }.map { (name, item) ->
            Row(name, item.amount, (unitPrice(item.id) ?: 0.0) * item.amount)
        }.let { list -> if (config.sortByAmount) list.sortedByDescending { it.amount } else list.sortedByDescending { it.value } }

        val lines = ArrayList<HudLine>()
        lines += HudLine("§e§lSack Display §7($heading)")
        val max = config.maxItemLines.coerceIn(1, 60)
        for (row in rows.take(max)) {
            val price = if (row.value > 0) " §7(§6${fmt(row.value)}§7)" else ""
            lines += HudLine("${PriceData.rarityColor(row.name)}${row.name}§7: §e${row.amount.addSeparators()}$price", smallIcon = ItemIcons.forItem(row.name, sackId(items[row.name])))
        }
        if (rows.size > max) lines += HudLine("§8+${rows.size - max} more")
        if (rows.isEmpty()) lines += HudLine("§7Empty")
        lines += HudLine("§eTotal price: §6${fmt(rows.sumOf { it.value })}")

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

    /** The icon id: the saved SkyBlock id, except shards (their NEU id differs, ItemIcons maps them by name). */
    private fun sackId(item: SackItem?): String? = item?.id?.takeIf { it.isNotEmpty() && !it.startsWith("SHARD_") && !it.contains(';') }

    private fun setSort(byAmount: Boolean) {
        config.sortByAmount = byAmount
        Config.save()
    }
}
