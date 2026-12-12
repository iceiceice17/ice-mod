package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.CorpseProfitData
import dev.ice.config.CorpseProfitTrackerConfig
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData

/**
 * Port of SkyHanni CorpseTracker + CorpseLoot (Glacite Mineshaft corpses), shown in /profit -> Corpses.
 *
 * Chat (colors removed):
 *   "  LAPIS CORPSE LOOT!"                     -> start, corpse type
 *   "    ☠ Fine Onyx Gemstone x2"              -> loot lines (4 spaces)
 *   "    Enchanted Book (Ice Cold I)"          -> book
 *   "▬▬▬…" (64)                                -> end: the corpse is counted
 *   "LUCKY! Your Resourceful perk saved your key from being consumed!" -> key not used
 * Glacite Powder is not counted (like SkyHanni). Keys (Tungsten / Umber / Skeleton) are subtracted at their Bazaar price.
 */
object CorpseProfitTracker : Listener {
    private val config: CorpseProfitTrackerConfig get() = Config.profitTrackers.corpses
    /** Turned on, and not on the Hypixel Alpha network (test server: nothing is tracked there). */
    private val tracking get() = config.enabled && !dev.ice.data.SkyBlockData.isAlpha

    /** Corpse type -> key item id (Lapis corpses need no key). */
    val keys = mapOf("Tungsten" to "TUNGSTEN_KEY", "Umber" to "UMBER_KEY", "Vanguard" to "SKELETON_KEY")
    val types = listOf("Lapis", "Tungsten", "Umber", "Vanguard")
    val typeColors = mapOf("Lapis" to "§9", "Tungsten" to "§7", "Umber" to "§6", "Vanguard" to "§f")

    private val startPattern = Regex("^\\s*(LAPIS|TUNGSTEN|UMBER|VANGUARD) CORPSE LOOT!\\s*$")
    private val endPattern = Regex("^▬{64}$")
    private val itemPattern = Regex("^ {4}(.+)$")
    private val bookPattern = Regex("^Enchanted Book \\((.+)\\)$")
    private val amountSuffix = Regex("^(.+?) x([\\d,]+)$")
    private val amountPrefix = Regex("^([\\d,]+)x (.+)$")
    private val leadingSymbols = Regex("^[^A-Za-z0-9]+")
    private const val RESOURCEFUL = "LUCKY! Your Resourceful perk saved your key from being consumed!"

    private var session = CorpseProfitData()
    private var lootType: String? = null
    private val loot = mutableListOf<Pair<String, Long>>()
    private var keySaved = false
    private var pendingChat: String? = null

    override fun onTick(ticks: Int) {
        pendingChat?.let {
            pendingChat = null
            dev.ice.utils.Chat.send(it)
        }
    }

    private fun total(): CorpseProfitData {
        val data = Config.data.corpseProfit.getOrPut(PestTracker.profileId) { CorpseProfitData() }
        fix(data)
        return data
    }

    @Suppress("SENSELESS_COMPARISON")
    private fun fix(data: CorpseProfitData) {
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        if (data.itemIds == null) data.itemIds = mutableMapOf()
        if (data.corpses == null) data.corpses = mutableMapOf()
        if (data.keysSaved == null) data.keysSaved = mutableMapOf()
    }

    private fun shown(): CorpseProfitData = if (config.showSession) session else total()

    val showingSession get() = config.showSession

    fun setSession(value: Boolean) {
        config.showSession = value
        Config.save()
    }

    /** Resets what is shown now; a total reset also clears the session. */
    fun resetShown() {
        session = CorpseProfitData()
        if (!config.showSession) {
            Config.data.corpseProfit[PestTracker.profileId] = CorpseProfitData()
            Config.save()
        }
    }

    override fun onWorldChange() {
        lootType = null
        loot.clear()
        keySaved = false
    }

    override fun onChat(message: String) {
        if (!tracking) return
        if (SkyBlockData.currentIsland != "Mineshaft") return

        startPattern.matchEntire(message)?.let { m ->
            lootType = m.groupValues[1].lowercase().replaceFirstChar(Char::uppercase)
            loot.clear()
            return
        }
        if (message.trim() == RESOURCEFUL) {
            keySaved = true
            return
        }
        val type = lootType ?: return

        if (endPattern.matches(message.trim())) {
            commit(type, loot.toList(), keySaved)
            lootType = null
            loot.clear()
            keySaved = false
            return
        }
        val line = itemPattern.matchEntire(message)?.groupValues?.get(1)?.trim() ?: return
        parseItem(line)?.let { loot += it }
    }

    private fun parseItem(line: String): Pair<String, Long>? {
        var name = line.replace(leadingSymbols, "").trim()
        var amount = 1L
        amountSuffix.matchEntire(name)?.let { m ->
            name = m.groupValues[1].trim()
            amount = m.groupValues[2].replace(",", "").toLongOrNull() ?: 1
        } ?: amountPrefix.matchEntire(name)?.let { m ->
            amount = m.groupValues[1].replace(",", "").toLongOrNull() ?: 1
            name = m.groupValues[2].trim()
        }
        bookPattern.matchEntire(name)?.let { name = it.groupValues[1].trim() }
        if (name.isEmpty() || name.equals("Glacite Powder", ignoreCase = true)) return null
        return name to amount
    }

    private fun commit(type: String, items: List<Pair<String, Long>>, saved: Boolean) {
        // Profit of this corpse in chat: loot value minus the key (if it was used)
        val value = items.sumOf { (name, amount) -> (PriceData.price(PriceData.idForName(name), config.priceSource) ?: 0.0) * amount }
        val key = keys[type]?.takeIf { !saved }?.let { keyPrice(it) } ?: 0.0
        val profit = value - key
        val color = typeColors[type] ?: "§f"
        val sign = if (profit >= 0) "§6+" else "§c-"
        // Sent on the next tick, so it shows under Hypixel's closing ▬▬▬ line, not above it
        if (tracking && config.profitInChat) pendingChat = "$color$type Corpse§7: $sign${PestProfitTracker.shortFormat(kotlin.math.abs(profit))}"
        if (!tracking) return
        for (data in listOf(session, total())) {
            data.corpses.merge(type, 1L, Long::plus)
            if (saved || type !in keys) data.keysSaved.merge(type, 1L, Long::plus)
            for ((name, amount) in items) {
                val item = dev.ice.data.ProfitIgnore.track(data.items, name)
                item.amount += amount
                item.timesGained++
                data.itemIds[name] = PriceData.idForName(name)
            }
        }
        Config.save()
    }

    // ---------------- Summary ----------------

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?)
    class KeyCost(val type: String, val used: Long, val cost: Double)
    class Summary(
        val entries: List<Entry>,
        val itemsValue: Double,
        val keys: List<KeyCost>,
        val keyCost: Double,
        val profit: Double,
        val corpses: Map<String, Long>,
        val totalCorpses: Long,
        val perCorpse: Double,
    )

    fun price(data: CorpseProfitData, name: String): Double? =
        PriceData.price(data.itemIds[name] ?: PriceData.idForName(name), config.priceSource)

    private fun keyPrice(id: String): Double = PriceData.price(id, config.priceSource) ?: 0.0

    fun summary(data: CorpseProfitData = shown()): Summary {
        fix(data)
        val entries = data.items.map { (name, item) -> Entry(name, item.amount, item.timesGained, price(data, name)?.let { it * item.amount }) }
            .sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val keyCosts = keys.mapNotNull { (type, id) ->
            val used = ((data.corpses[type] ?: 0L) - (data.keysSaved[type] ?: 0L)).coerceAtLeast(0)
            if (used == 0L) null else KeyCost(type, used, used * keyPrice(id))
        }
        val keyCost = keyCosts.sumOf { it.cost }
        val profit = itemsValue - keyCost
        val totalCorpses = data.corpses.values.sum()
        return Summary(
            entries, itemsValue, keyCosts, keyCost, profit,
            types.mapNotNull { t -> data.corpses[t]?.let { t to it } }.toMap(), totalCorpses,
            if (totalCorpses > 0) profit / totalCorpses else 0.0,
        )
    }
}
