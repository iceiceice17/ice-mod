package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.ExperimentsData
import dev.ice.config.ExperimentsTrackerConfig
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.render.HudRenderer
import dev.ice.utils.addSeparators
import dev.ice.utils.formatDuration
import dev.ice.utils.now
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/**
 * Port of SkyHanni ExperimentsProfitTracker (features/inventory/experimentationtable), Total only:
 *  - "Experiment Over" / "Superpairs Rewards": the rewards in the lore of slot 13 (Superpairs) or 11
 *    (Chronomatron / Ultrasequencer) are added when the menu closes, unless "Decline" was clicked;
 *  - " +300k Enchanting Exp" -> Enchanting Exp (shown separately, not converted to coins);
 *  - " +[Lvl 1] Guardian" -> Guardian pet with a fixed price by rarity (lore color);
 *  - "☕ You bought a bonus charge for the Experimentation Table! (n/3)" -> 150 / 300 / 500 bits;
 *  - Experience Bottles used near the table (thrown, or used from the inventory in "Bottles of Enchanting")
 *    and bottles bought in "Bottles of Enchanting" are the start cost (price = max of Bazaar and NPC).
 * Experiments Done counts Superpairs, like SkyHanni.
 */
object ExperimentsProfitTracker : HudFeature {
    private val config: ExperimentsTrackerConfig get() = Config.profitTrackers.experiments
    /** Turned on, and not on the Hypixel Alpha network (test server: nothing is tracked there). */
    private val tracking get() = config.enabled && !dev.ice.data.SkyBlockData.isAlpha

    override val label = "Experiments Profit Tracker"
    override val position get() = config.position
    override val defaultPosition get() = ExperimentsTrackerConfig.DEFAULT_POSITION

    /** Fixed Guardian pet prices (Mythic cannot drop from experiments). */
    private val guardianPrices = mapOf(
        "Guardian (Rare)" to 1_000.0,
        "Guardian (Epic)" to 100_000.0,
        "Guardian (Legendary)" to 250_000.0,
    )

    private val experimentTitle = Regex("^(Superpairs|Chronomatron|Ultrasequencer) \\(.+\\)$")
    private val rewardTitles = setOf("Experiment Over", "Superpairs Rewards")
    private val tableTitles = setOf("Experimentation Table", "Bottles of Enchanting", "Superpairs Rewards", "Experiment Over")

    private val expPattern = Regex("^\\+?\\s*(?<amount>[\\d,.]+)(?<k>[kKmM]?) Enchanting Exp.*$")
    private val petPattern = Regex("^\\+?\\s*\\[Lvl \\d+] (?<pet>.+?)$")
    private val amountBefore = Regex("^(?<amount>[\\d,]+)x (?<item>.+)$")
    private val amountAfter = Regex("^(?<item>.+?) x(?<amount>[\\d,]+)$")
    private val bonusChargePattern = Regex("You bought a bonus charge for the Experimentation Table! \\((?<charge>\\d)/3\\)")

    private val bottleIds = listOf("EXP_BOTTLE", "GRAND_EXP_BOTTLE", "TITANIC_EXP_BOTTLE", "COLOSSAL_EXP_BOTTLE")
    private val bottleSlots = mapOf(11 to "EXP_BOTTLE", 12 to "GRAND_EXP_BOTTLE", 14 to "TITANIC_EXP_BOTTLE", 15 to "COLOSSAL_EXP_BOTTLE")

    // ---------------- State ----------------

    private class Reward(val name: String, val amount: Long, val color: String)

    private class Pending(val hash: Int, val superpairs: Boolean, val xp: Long, val items: List<Reward>)

    private var currentTitle: String? = null
    private var lastExperiment: String? = null
    private var pending: Pending? = null
    private var declined = false
    private var lastCommittedHash = 0
    private var lastSecond = 0L

    /** Where the Experimentation Table was last opened (bottles used within 15 blocks count). */
    private var tablePos: DoubleArray? = null
    private var lastBottleCounts: Map<String, Int>? = null
    private var lastHeldBottle = 0L

    fun data(): ExperimentsData {
        val data = Config.data.experimentsProfit.getOrPut(PestTracker.profileId) { ExperimentsData() }
        @Suppress("SENSELESS_COMPARISON")
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        @Suppress("SENSELESS_COMPARISON")
        if (data.colors == null) data.colors = mutableMapOf()
        @Suppress("SENSELESS_COMPARISON")
        if (data.timeSpent == null) data.timeSpent = mutableMapOf()
        return data
    }

    override fun isEnabled() = tracking

    override fun shownInEditor() = config.enabled && onPrivateIsland()

    /** The Experimentation Table is on the private island: shown only there. */
    private fun onPrivateIsland() = dev.ice.data.SkyBlockData.currentIsland == "Private Island"

    override fun previewLines() = listOf(
        HudLine("§e§lExperiments Profit Tracker"),
        HudLine(" §71x §5Guardian (Epic)§7: §6100k"),
        HudLine(" §72x §9Growth VI§7: §61.2M"),
        HudLine(" §73x §6Titanic Experience Bottle§7: §6420k"),
        HudLine("§eExperiments Done: §a12"),
        HudLine("§bEnchanting Exp: §31.8M"),
        HudLine("§eTotal Cost: §c-120k §7| §b-950 Bits"),
        HudLine("§eTotal Profit: §61,632,000 coins"),
    )

    // ---------------- Reading screens ----------------

    private fun title(screen: Screen?): String? =
        (screen as? AbstractContainerScreen<*>)?.let { SkyBlockData.stripColor(it.title.string).trim() }

    override fun onTick(ticks: Int) {
        if (!tracking) return
        val title = title(mc.gui.screen())
        if (title != currentTitle) {
            onTitleChange(currentTitle, title)
            currentTitle = title
        }
        if (title in rewardTitles) runCatching { readRewards(title!!) }
        runCatching { checkUsedBottles(title) }

        // Time spent in each experiment type
        val second = now() / 1000
        if (second != lastSecond) {
            lastSecond = second
            PriceData.tick()
            experimentTitle.matchEntire(title ?: "")?.let { m ->
                val type = m.groupValues[1]
                val spent = data().timeSpent
                spent[type] = (spent[type] ?: 0L) + 1
                if (second % 30 == 0L) Config.save()
            }
        }
    }

    private fun onTitleChange(old: String?, new: String?) {
        if (new == "Experimentation Table") mc.player?.let { tablePos = doubleArrayOf(it.x, it.y, it.z) }
        experimentTitle.matchEntire(new ?: "")?.let { lastExperiment = it.groupValues[1] }
        if (old in rewardTitles && new !in rewardTitles) {
            // Reward menu closed: claimed unless "Decline" was clicked
            val p = pending
            if (p != null && !declined && p.hash != lastCommittedHash) commit(p)
            pending = null
            declined = false
        }
        if (new in rewardTitles && old !in rewardTitles) {
            pending = null
            declined = false
        }
    }

    private fun readRewards(title: String) {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return
        val superpairs = title == "Superpairs Rewards" || (title == "Experiment Over" && lastExperiment == "Superpairs")
        val slots = screen.menu.slots
        val preferred = if (superpairs) listOf(13, 11) else listOf(11, 13)
        for (index in preferred) {
            val stack = slots.getOrNull(index)?.item ?: continue
            val parsed = parseLore(stack, superpairs) ?: continue
            pending = parsed
            return
        }
    }

    private fun parseLore(stack: ItemStack, superpairs: Boolean): Pending? {
        if (stack.isEmpty) return null
        val lines = stack.get(DataComponents.LORE)?.lines() ?: return null
        val plain = lines.map { SkyBlockData.stripColor(it.string).trim() }
        val start = plain.indexOfFirst { it.startsWith("Rewards") }
        if (start < 0) return null
        val end = plain.indexOfFirst { it.startsWith("Click to claim") }.let { if (it < 0) plain.size else it }
        var xp = 0L
        val items = mutableListOf<Reward>()
        for (i in start + 1 until end) {
            val text = plain[i]
            if (text.isEmpty()) continue
            val reward = text.removePrefix("+").trim()
            val expMatch = expPattern.matchEntire(text)
            if (expMatch != null) {
                val m = expMatch
                val base = m.groups["amount"]!!.value.replace(",", "").toDoubleOrNull() ?: 0.0
                val mult = when (m.groups["k"]!!.value.lowercase()) {
                    "k" -> 1_000.0
                    "m" -> 1_000_000.0
                    else -> 1.0
                }
                xp += Math.round(base * mult)
                continue
            }
            val petMatch = petPattern.matchEntire(text)
            if (petMatch != null) {
                val m = petMatch
                val pet = m.groups["pet"]!!.value.trim()
                val color = colorOf(lines[i], pet)
                items += Reward("$pet (${rarityOf(color)})", 1, color)
                continue
            }
            var name = reward
            var amount = 1L
            amountBefore.matchEntire(reward)?.let { name = it.groups["item"]!!.value; amount = it.groups["amount"]!!.value.replace(",", "").toLong() }
            amountAfter.matchEntire(reward)?.let { name = it.groups["item"]!!.value; amount = it.groups["amount"]!!.value.replace(",", "").toLong() }
            // "+3 Superpairs clicks": extra clicks for side quests, not an item
            if (name.trim().endsWith("Superpairs clicks", ignoreCase = true) || name.trim().endsWith("Superpairs click", ignoreCase = true)) continue
            items += Reward(name.trim(), amount, colorOf(lines[i], name.trim()))
        }
        if (xp == 0L && items.isEmpty()) return null
        val hash = plain.subList(start, end).hashCode()
        return Pending(hash, superpairs, xp, items)
    }

    private fun commit(p: Pending) {
        lastCommittedHash = p.hash
        val data = data()
        data.xpGained += p.xp
        if (p.superpairs) data.experimentsDone++
        for (reward in p.items) {
            val item = dev.ice.data.ProfitIgnore.track(data.items, reward.name)
            item.amount += reward.amount
            item.timesGained++
            if (reward.color != "§f" || reward.name !in data.colors) data.colors[reward.name] = reward.color
        }
        Config.save()
    }

    // ---------------- Colors ----------------

    private val colorCodes = mapOf(
        0x000000 to "§0", 0x0000AA to "§1", 0x00AA00 to "§2", 0x00AAAA to "§3", 0xAA0000 to "§4", 0xAA00AA to "§5",
        0xFFAA00 to "§6", 0xAAAAAA to "§7", 0x555555 to "§8", 0x5555FF to "§9", 0x55FF55 to "§a", 0x55FFFF to "§b",
        0xFF5555 to "§c", 0xFF55FF to "§d", 0xFFFF55 to "§e", 0xFFFFFF to "§f",
    )

    private val colorCodePattern = Regex("§([0-9a-f])")

    /** Color of the part of the lore line that contains [name] (§ codes or component styles). */
    private fun colorOf(line: Component, name: String): String {
        val raw = line.string
        if (raw.contains('§')) {
            val index = raw.indexOf(name.take(4)).takeIf { it >= 0 } ?: raw.length
            val code = colorCodePattern.findAll(raw.substring(0, index)).lastOrNull()?.groupValues?.get(1)
            if (code != null) return "§$code"
        }
        return runCatching {
            val word = name.substringBefore(' ').ifEmpty { name }
            val part = line.toFlatList().firstOrNull { it.string.contains(word) } ?: return@runCatching null
            val value = part.style.color?.value ?: return@runCatching null
            colorCodes[value and 0xFFFFFF]
        }.getOrNull() ?: "§f"
    }

    private fun rarityOf(color: String) = when (color) {
        "§a" -> "Uncommon"
        "§9" -> "Rare"
        "§5" -> "Epic"
        "§6" -> "Legendary"
        "§d" -> "Mythic"
        else -> "Common"
    }

    // ---------------- Costs ----------------

    override fun onWorldChange() {
        tablePos = null
        lastBottleCounts = null
    }

    override fun onChat(message: String) {
        if (!tracking) return
        val m = bonusChargePattern.find(message) ?: return
        val bits = when (m.groups["charge"]!!.value) {
            "1" -> 150
            "2" -> 300
            "3" -> 500
            else -> 0
        }
        data().bitCost += bits
        Config.save()
    }

    private fun bottleCounts(): Map<String, Int>? {
        val inv = mc.player?.inventory ?: return null
        val counts = HashMap<String, Int>()
        for (i in 0 until inv.containerSize) {
            val stack = inv.getItem(i)
            val id = SkyBlockData.skyBlockId(stack) ?: continue
            if (id in bottleIds) counts[id] = (counts[id] ?: 0) + stack.count
        }
        return counts
    }

    private fun nearTable(): Boolean {
        val pos = tablePos ?: return false
        val player = mc.player ?: return false
        val dx = player.x - pos[0]
        val dy = player.y - pos[1]
        val dz = player.z - pos[2]
        return dx * dx + dy * dy + dz * dz <= 15.0 * 15.0
    }

    /**
     * Bottles that leave the inventory near the table: thrown (a bottle was in hand, no menu open)
     * or used in "Bottles of Enchanting". Moving them into chests / storage is not counted.
     */
    private fun checkUsedBottles(title: String?) {
        // Nothing to do until the table was opened on this server (and only within 15 blocks of it)
        if (tablePos == null) return
        if (!nearTable()) {
            lastBottleCounts = null
            return
        }
        if (SkyBlockData.heldItemId in bottleIds) lastHeldBottle = now()
        val counts = bottleCounts() ?: return
        val last = lastBottleCounts
        lastBottleCounts = counts
        if (last == null || !nearTable()) return
        val counted = when {
            mc.gui.screen() == null -> now() - lastHeldBottle < 1500
            title == "Bottles of Enchanting" -> true
            else -> false
        }
        if (!counted) return
        var cost = 0.0
        for (id in bottleIds) {
            val used = (last[id] ?: 0) - (counts[id] ?: 0)
            if (used > 0) cost += bottlePrice(id) * used
        }
        if (cost > 0) {
            data().startCost += Math.round(cost)
            Config.save()
        }
    }

    private fun bottlePrice(id: String): Double {
        val bazaar = PriceData.price(id, PriceData.Source.SELL_OFFER) ?: 0.0
        val npc = PriceData.npcPrice(id) ?: 0.0
        return maxOf(bazaar, npc)
    }

    private fun inventoryHas(id: String): Boolean {
        val inv = mc.player?.inventory ?: return false
        for (i in 0 until inv.containerSize) {
            if (SkyBlockData.skyBlockId(inv.getItem(i)) == id) return true
        }
        return false
    }

    /** "Bottles of Enchanting": the bottle is bought when it is not in the inventory (SkyHanni). */
    private fun onBottleClick(screen: AbstractContainerScreen<*>, slotIndex: Int) {
        val fallback = bottleSlots[slotIndex] ?: return
        val stack = screen.menu.slots.getOrNull(slotIndex)?.item
        val id = SkyBlockData.skyBlockId(stack)?.takeIf { it in bottleIds } ?: fallback
        // From the inventory -> counted by checkUsedBottles
        if (inventoryHas(id)) return
        val cost = bottlePrice(id)
        if (cost <= 0) return
        data().startCost += Math.round(cost)
        Config.save()
    }

    // ---------------- Display ----------------

    override fun lines(): List<HudLine> = emptyList()

    private val hookedScreens = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hookedScreens.add(screen)) return@register
            ScreenEvents.afterExtract(screen).register { s, graphics, _, _, _ -> dev.ice.utils.Perf.measure("menu: experiments profit") { drawInInventory(s, graphics) } }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                runCatching { onClick(s, event.x(), event.y()) }
                true
            }
        }
    }

    private fun onClick(screen: Screen, x: Double, y: Double) {
        if (!tracking) return
        val container = screen as? AbstractContainerScreen<*> ?: return
        val title = title(container) ?: return
        val slotIndex = slotAt(container, x, y) ?: return
        val chestSize = (container.menu.slots.size - 36).coerceAtLeast(0)
        if (slotIndex >= chestSize) return
        when (title) {
            in rewardTitles -> {
                val name = SkyBlockData.stripColor(container.menu.slots[slotIndex].item.hoverName.string)
                if (name.contains("Decline")) declined = true
            }
            "Bottles of Enchanting" -> onBottleClick(container, slotIndex)
        }
    }

    private fun isTableScreen(title: String?) = title != null && (title in tableTitles || experimentTitle.matches(title))

    private var inventoryLines: List<HudLine>? = null
    private var inventoryLinesTime = 0L

    private fun drawInInventory(screen: Screen, g: GuiGraphicsExtractor) {
        if (!tracking || mc.gui.hud.isHidden || !onPrivateIsland() || !isTableScreen(title(screen))) return
        // Rebuilt 10 times a second, not every frame
        val cached = inventoryLines
        val lines = if (cached != null && now() - inventoryLinesTime < 100) cached else {
            drawDisplay().also {
                inventoryLines = it
                inventoryLinesTime = now()
            }
        }
        HudRenderer.renderLines(g, config.position, lines)
    }

    private val maxLines get() = config.maxItemLines.coerceIn(1, 15)

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?, val color: String)
    class Summary(
        val entries: List<Entry>,
        val itemsValue: Double,
        val experimentsDone: Long,
        val xpGained: Long,
        val startCost: Long,
        val bitCost: Long,
        val profit: Double,
        val perExperiment: Double,
        val xpPerExperiment: Long,
        val timeSpent: Map<String, Long>,
        val totalSeconds: Long,
    )

    fun price(name: String): Double? = guardianPrices[name] ?: PriceData.trackerPrice(name, config.priceSource)

    fun summary(data: ExperimentsData = data()): Summary {
        val entries = data.items.map { (name, item) ->
            Entry(name, item.amount, item.timesGained, price(name)?.let { it * item.amount }, data.colors[name] ?: PriceData.rarityColor(name))
        }.sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val profit = itemsValue - data.startCost
        val done = data.experimentsDone
        val seconds = data.timeSpent.values.sum()
        return Summary(
            entries, itemsValue, done, data.xpGained, data.startCost, data.bitCost, profit,
            if (done > 0) profit / done else 0.0,
            if (done > 0) data.xpGained / done else 0L,
            data.timeSpent.toList().sortedByDescending { it.second }.toMap(),
            seconds,
        )
    }

    private fun fmt(value: Double) = PestProfitTracker.shortFormat(value)

    private fun drawDisplay(): List<HudLine> = buildList {
        val sum = summary()
        add(HudLine("§e§lExperiments Profit Tracker"))
        for ((index, entry) in sum.entries.withIndex()) {
            if (index >= maxLines) break
            val valueText = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            add(HudLine("§7${entry.amount.addSeparators()}x ${entry.color}${entry.name}§7: $valueText", smallIcon = dev.ice.utils.ItemIcons.hudIcon(entry.name)))
        }
        if (sum.entries.size > maxLines) add(HudLine(" §8+${sum.entries.size - maxLines} more"))
        add(HudLine("§eExperiments Done: §a${sum.experimentsDone.addSeparators()}"))
        add(HudLine(smallIcon = dev.ice.utils.ItemIcons.hudIcon("Enchanting Exp"), text = "§bEnchanting Exp: §3${fmt(sum.xpGained.toDouble())}" + if (sum.xpPerExperiment > 0) " §7(${fmt(sum.xpPerExperiment.toDouble())}/exp)" else ""))
        val bits = if (sum.bitCost > 0) " §7| §b-${sum.bitCost.addSeparators()} Bits" else ""
        add(HudLine("§eTotal Cost: §c-${fmt(sum.startCost.toDouble())}$bits"))
        val color = if (sum.profit >= 0) "§6" else "§c"
        add(HudLine("§eTotal Profit: $color${Math.round(sum.profit).addSeparators()} coins"))
        if (sum.experimentsDone > 0) add(HudLine("§ePer experiment: §6${fmt(sum.perExperiment)}"))
        if (!PriceData.hasPrices) add(HudLine(PriceData.lastError?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices..."))
    }

    // ---------------- Commands ----------------

    fun reset() {
        Config.data.experimentsProfit[PestTracker.profileId] = ExperimentsData()
        Config.save()
    }

    fun formatTime(seconds: Long) = if (seconds > 0) formatDuration(seconds * 1000) else "0s"

    // ---------------- Slots ----------------

    private val leftField by lazy { field("leftPos") }
    private val topField by lazy { field("topPos") }

    private fun field(name: String) = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()

    private fun slotAt(container: AbstractContainerScreen<*>, mouseX: Double, mouseY: Double): Int? {
        val left = leftField?.getInt(container) ?: return null
        val top = topField?.getInt(container) ?: return null
        val slots = container.menu.slots
        for (i in slots.indices) {
            val x = left + slots[i].x
            val y = top + slots[i].y
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) return i
        }
        return null
    }
}
