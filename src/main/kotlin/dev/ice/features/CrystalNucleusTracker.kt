package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.CrystalNucleusData
import dev.ice.config.CrystalNucleusTrackerConfig
import dev.ice.data.AuctionData
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.utils.addSeparators
import net.minecraft.network.chat.Component

/**
 * Crystal Nucleus Profit Tracker (like SkyHanni CrystalNucleusTracker + CrystalNucleusApi), Crystal Hollows:
 *  - a run's loot from the chat bundle: "CRYSTAL NUCLEUS LOOT BUNDLE" ... the "    Item x2" lines (powder skipped,
 *    books "Enchanted Book (Lapidary I)") ... a line of 64 "▬";
 *  - your Bal pet: "<you> has obtained [Lvl 1] Bal!" (gold = Legendary, purple = Epic);
 *  - Bal Shards: "You caught x2 Bal Shards!", charm / loot share;
 *  - costs per run: a Jungle Key, and the 6 Robot Parts or a Precursor Apparatus for Professor Robot (setting).
 * Shown in a HUD in the Crystal Nucleus (or the whole Crystal Hollows) and in /profit -> Nucleus.
 */
object CrystalNucleusTracker : HudFeature, dev.ice.render.InventoryHud.Overlay {
    private val config: CrystalNucleusTrackerConfig get() = Config.profitTrackers.nucleus
    private val tracking get() = config.enabled && !SkyBlockData.isAlpha

    override val label = "Crystal Nucleus Tracker"
    override val position get() = config.position
    override val defaultPosition get() = CrystalNucleusTrackerConfig.DEFAULT_POSITION

    private val ROBOT_PARTS = listOf("CONTROL_SWITCH", "ELECTRON_TRANSMITTER", "FTX_3070", "ROBOTRON_REFLECTOR", "SUPERLITE_MOTOR", "SYNTHETIC_HEART")
    val usages = listOf("Robot Parts", "Precursor Apparatus")

    private fun inHollows() = SkyBlockData.stableIsland.equals("Crystal Hollows", ignoreCase = true)
    private fun inNucleus() = SkyBlockData.scoreboardLines.any { it.contains("Crystal Nucleus") }

    // ---------------- Data ----------------

    private var session = CrystalNucleusData()

    @Suppress("SENSELESS_COMPARISON")
    private fun fix(data: CrystalNucleusData): CrystalNucleusData {
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        if (data.itemIds == null) data.itemIds = mutableMapOf()
        // Saved with the gemstone icon in front (4.2.6): merged under the plain name, the id worked out again
        if (data.items.keys.any { leadingIcon.containsMatchIn(it) }) {
            for (key in data.items.keys.filter { leadingIcon.containsMatchIn(it) }) {
                val item = data.items.remove(key) ?: continue
                val plain = key.replace(leadingIcon, "")
                val into = dev.ice.data.ProfitIgnore.track(data.items, plain)
                into.amount += item.amount
                into.timesGained += item.timesGained
                data.itemIds.remove(key)
                data.itemIds[plain] = PriceData.idForName(plain)
            }
        }
        return data
    }

    private fun total(): CrystalNucleusData = fix(Config.data.nucleusProfit.getOrPut(PestTracker.profileId) { CrystalNucleusData() })

    fun shown(): CrystalNucleusData = if (config.showSession) session else total()

    val showingSession get() = config.showSession

    fun setSession(value: Boolean) {
        config.showSession = value
        Config.save()
    }

    fun resetShown() {
        session = CrystalNucleusData()
        if (!config.showSession) {
            Config.data.nucleusProfit[PestTracker.profileId] = CrystalNucleusData()
            Config.save()
        }
    }

    private fun modify(block: (CrystalNucleusData) -> Unit) {
        block(session)
        block(total())
        Config.save()
    }

    private fun addItem(name: String, id: String, amount: Long) = modify { data ->
        val item = dev.ice.data.ProfitIgnore.track(data.items, name)
        item.amount += amount
        item.timesGained++
        data.itemIds[name] = id
    }

    // ---------------- Chat ----------------

    private val separator = "▬".repeat(64)
    private var inLoot = false
    private val loot = LinkedHashMap<String, Long>()
    private val countFirst = Regex("^([\\d,]+)x (.+)$")
    private val countLast = Regex("^(.+?) x([\\d,]+)$")
    private val book = Regex("^Enchanted Book \\((.+)\\)$")
    private val leadingIcon = Regex("^[^A-Za-z0-9\\[(]+")
    private val balObtained = Regex("^(?:\\[[^]]+] )?([A-Za-z0-9_]{1,16}) has obtained \\[Lvl 1] Bal!$")
    private val caughtShards = Regex("^You caught(?: an?)?(?: x(\\d+))? Bal Shards?!$")
    private val otherShards = Regex("^(?:CHARM! You charmed the .+ and received (\\d+)|LOOT SHARE!? You received (?:an?|(\\d+)x?)) Bal Shards?.*!$")

    override fun onChat(message: String) {
        if (!tracking || !inHollows()) return
        val text = message.trimEnd()
        if (text.contains("CRYSTAL NUCLEUS LOOT BUNDLE")) {
            inLoot = true
            loot.clear()
            return
        }
        caughtShards.matchEntire(text.trim())?.let { m ->
            addItem("Bal Shard", "SHARD_BAL", m.groupValues[1].toLongOrNull() ?: 1L)
            return
        }
        otherShards.matchEntire(text.trim())?.let { m ->
            addItem("Bal Shard", "SHARD_BAL", (m.groupValues[1].ifEmpty { m.groupValues[2] }).toLongOrNull() ?: 1L)
            return
        }
        if (!inLoot) return
        if (text.trim() == separator) {
            inLoot = false
            finishRun()
            return
        }
        // Loot lines start with 4 spaces (the "REWARDS" title doesn't)
        if (!text.startsWith("    ")) return
        val line = text.trim()
        val (rawName, amount) = countFirst.matchEntire(line)?.let { it.groupValues[2] to it.groupValues[1] }
            ?: countLast.matchEntire(line)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: (line to "1")
        if (rawName.contains(" Powder")) return
        // Gemstones come with their icon in front ("❤ Fine Ruby Gemstone"): name only
        val plain = rawName.replace(leadingIcon, "")
        val name = book.matchEntire(plain)?.groupValues?.get(1) ?: plain
        loot.merge(name, amount.replace(",", "").toLongOrNull() ?: 1L, Long::plus)
    }

    private fun finishRun() {
        modify { it.runs++ }
        for ((name, amount) in loot) addItem(name, PriceData.idForName(name), amount)
        loot.clear()
    }

    /** Your Bal pet (its rarity by the name's color: gold Legendary, purple Epic). */
    fun onChatComponent(message: Component) {
        if (!tracking || !inHollows()) return
        val text = SkyBlockData.stripColor(message.string).trim()
        val m = balObtained.matchEntire(text) ?: return
        if (!m.groupValues[1].equals(mc.player?.gameProfile?.name(), ignoreCase = true)) return
        when (RareDrops.colorOf(message, "Bal")) {
            "§6" -> addItem("Bal (Legendary)", "BAL;4", 1)
            "§5" -> addItem("Bal (Epic)", "BAL;3", 1)
        }
    }

    override fun onWorldChange() {
        inLoot = false
        loot.clear()
    }

    // ---------------- Summary ----------------

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?)
    class Summary(
        val entries: List<Entry>,
        val itemsValue: Double,
        val runs: Long,
        val keyCost: Double,
        val partsCost: Double,
        val profit: Double,
        val perRun: Double,
    )

    /** Gem crystals (Jade, Jasper, Ruby...) are soulbound: any lowest BIN is a junk listing, so show "?". */
    private fun isGemCrystal(id: String) = id.endsWith("_CRYSTAL") && !PriceData.onBazaar(id)

    private fun priceOf(id: String): Double? {
        if (isGemCrystal(id)) return null
        if (!PriceData.onBazaar(id)) AuctionData.lowestBin(id)?.let { return it }
        return PriceData.price(id, config.priceSource)
    }

    fun price(data: CrystalNucleusData, name: String): Double? = priceOf(data.itemIds[name] ?: PriceData.idForName(name))

    fun usesApparatus() = config.professorUsage == "Precursor Apparatus"

    /** One run's Professor Robot cost: the 6 parts, or a Precursor Apparatus. */
    private fun partsPerRun(): Double =
        if (usesApparatus()) priceOf("PRECURSOR_APPARATUS") ?: 0.0 else ROBOT_PARTS.sumOf { priceOf(it) ?: 0.0 }

    fun summary(): Summary {
        val data = fix(shown())
        val entries = data.items.map { (name, item) -> Entry(name, item.amount, item.timesGained, price(data, name)?.let { it * item.amount }) }
            .sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val keyCost = (priceOf("JUNGLE_KEY") ?: 0.0) * data.runs
        val partsCost = partsPerRun() * data.runs
        val profit = itemsValue - keyCost - partsCost
        return Summary(entries, itemsValue, data.runs, keyCost, partsCost, profit, if (data.runs > 0) profit / data.runs else 0.0)
    }

    // ---------------- HUD ----------------

    override fun isEnabled() = tracking && config.showHud

    private fun hudHere() = isEnabled() && inHollows() && (!config.onlyInNucleus || inNucleus())

    override fun shownInEditor() = isEnabled() && inHollows()

    private var lastSecond = 0L

    override fun onTick(ticks: Int) {
        if (!hudHere()) return
        val second = System.currentTimeMillis() / 1000
        if (second != lastSecond) {
            lastSecond = second
            AuctionData.tick()
        }
    }

    override fun lines(): List<HudLine> {
        if (mc.gui.screen() is net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>) return emptyList()
        return if (hudHere()) draw() else emptyList()
    }

    override fun previewLines() = draw()

    override val perfLabel = "nucleus profit"

    override fun inventoryDisplay(screen: net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>): dev.ice.render.InventoryHud.Display? {
        if (!hudHere()) return null
        val lines = draw()
        val prefix = "§7Show: "
        val session = if (config.showSession) "§b§l[Session]" else "§7Session"
        val total = if (!config.showSession) "§b§l[Total]" else "§7Total"
        return dev.ice.render.InventoryHud.Display(
            lines + HudLine("$prefix$session §8| $total"),
            listOf(
                dev.ice.render.InventoryHud.Button(lines.size, prefix, session) { setSession(true) },
                dev.ice.render.InventoryHud.Button(lines.size, "$prefix$session §8| ", total) { setSession(false) },
            ),
        )
    }

    private fun draw(): List<HudLine> = buildList {
        val sum = summary()
        val fmt = PestProfitTracker::shortFormat
        add(HudLine("§e§lCrystal Nucleus Profit " + if (config.showSession) "§7(Session)" else "§7(Total)"))
        if (sum.runs == 0L && sum.entries.isEmpty()) {
            add(HudLine("§7Do a run to start tracking!"))
            return@buildList
        }
        val max = config.maxItemLines.coerceIn(1, 15)
        for ((index, entry) in sum.entries.withIndex()) {
            if (index >= max) break
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            add(HudLine("§7${entry.amount.addSeparators()}x ${PriceData.rarityColor(entry.name)}${entry.name}§7: $value", smallIcon = dev.ice.utils.ItemIcons.hudIcon(entry.name)))
        }
        if (sum.entries.size > max) add(HudLine(" §8+${sum.entries.size - max} more"))
        add(HudLine(" §7${sum.runs}x §5Jungle Key§7: §c-${fmt(sum.keyCost)}"))
        val parts = if (usesApparatus()) "§5Precursor Apparatus" else "§9Robot Parts"
        add(HudLine(" §7${if (usesApparatus()) sum.runs else sum.runs * 6}x $parts§7: §c-${fmt(sum.partsCost)}"))
        add(HudLine("§7Runs completed: §e${sum.runs.addSeparators()}"))
        val color = if (sum.profit >= 0) "§6" else "§c"
        add(HudLine("§eTotal Profit: $color${sum.profit.addSeparators()} coins"))
        add(HudLine("§ePer run: $color${fmt(sum.perRun)}"))
    }
}
