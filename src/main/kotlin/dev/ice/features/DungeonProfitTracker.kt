package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.DungeonProfitData
import dev.ice.config.DungeonProfitTrackerConfig
import dev.ice.data.AuctionData
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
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
 * Dungeon Profit Tracker (Session + Total), dungeon reward chests only (no Kuudra).
 * Reading the chest works like SkyHanni InstanceChestProfit:
 *  - chest menus "Wood Chest" ... "Bedrock Chest" (end of the run or Croesus);
 *  - the items of the chest, cost in the lore of slot 31 ("250,000 Coins", "Dungeon Chest Key", "FREE").
 * A chest counts once it is really opened: "Open Reward Chest" (slot 31) was clicked and the menu closed
 * within a few seconds without an error message (not enough coins / no key). The same chest is not counted twice (same loot within 1 s).
 * No HUD: shown only in /profit (Dungeons tab). Kismet Feathers used for rerolls count as a cost.
 * Block Kismet Feather: the reroll button can't be clicked while the chest has a selected item (KismetItems);
 * hold Shift to reroll anyway (shown in the button tooltip like SkyHanni's visitor block).
 * Runs: "> EXTRA STATS <" at the end of a run, floor from the scoreboard ("The Catacombs (F7)").
 * Prices: Bazaar (selected source) for everything (books, essence, scrolls, ...), lowest BIN only for Necron's Handle,
 * Shiny Necron's Handle, Necron Dye, Master Skulls, pets (Spirit) and dungeon armor / weapons (by the item type
 * in the last lore line).
 */
object DungeonProfitTracker : Listener {
    private val config: DungeonProfitTrackerConfig get() = Config.profitTrackers.dungeons
    /** Turned on, and not on the Hypixel Alpha network (test server: nothing is tracked there). */
    private val tracking get() = config.enabled && !dev.ice.data.SkyBlockData.isAlpha


    private val chestTypes = listOf("Wood", "Gold", "Diamond", "Emerald", "Obsidian", "Bedrock")
    private val chestTitle = Regex("^(?<type>Wood|Gold|Diamond|Emerald|Obsidian|Bedrock)(?: Chest)?$")
    private const val OPEN_SLOT = 31

    /** "Master Catacombs - Floor VII" / "Catacombs - Floor V" / "Catacombs - Entrance" (Croesus). */
    private val croesusTitle = Regex("^(?<master>Master )?Catacombs - (?:Floor (?<floor>[IVX]+)|Entrance)$")
    /** Scoreboard: "The Catacombs (F7)" / "(M7)" / "(E)". */
    private val scoreboardFloor = Regex("The Catacombs \\((?<floor>[FM][1-7]|E)\\)")
    private val essencePattern = Regex("^(?<name>\\w+) Essence x(?<count>[\\d,]+)$")
    private val coinsPattern = Regex("^(?<amount>[\\d,]+) Coins$")
    private val amountSuffix = Regex("^(?<name>.+?) x(?<count>[\\d,]+)$")
    private val petType = Regex("\\\\*\"type\\\\*\":\\\\*\"([A-Z_]+)")
    private val petTier = Regex("\\\\*\"tier\\\\*\":\\\\*\"([A-Z_]+)")
    private val petLevel = Regex("^\\[Lvl \\d+] ")
    private val colorCodePattern = Regex("§([0-9a-f])")
    private val tiers = listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC")
    private val enchantTag = Regex("enchantments:\\{\"?(?<name>[a-z_]+)\"?:(?<level>\\d+)")

    /** Last lore line like "LEGENDARY DUNGEON SWORD" / "EPIC DUNGEON HELMET": armor and weapons. */
    private val auctionIds = setOf("NECRON_HANDLE", "SHINY_NECRON_HANDLE", "DYE_NECRON")
    private val failMessages = listOf("don't have enough", "do not have enough", "need a dungeon chest key", "cannot afford")

    // ---------------- State ----------------

    private class Reward(val name: String, val amount: Long, val priceId: String?, val auction: Boolean, val color: String)

    private class Chest(val type: String, val rewards: List<Reward>, val coins: Long, val key: Boolean, val hash: Int)

    private var session = DungeonProfitData()
    private var currentTitle: String? = null
    private var lastScoreboardFloor: String? = null
    private var shownChest: Chest? = null
    /** Chests whose Open was clicked, waiting for the menu to close / "Already opened" (several when opened fast at Croesus). */
    private class Pending(val chest: Chest, val since: Long, var closed: Boolean = false)
    private val pending = ArrayList<Pending>()
    /** Chest hash -> when it was counted. Only for 1 s (a double click on Open): chests of other runs can have the very same loot, also opened one after another at Croesus. */
    private val counted = HashMap<Int, Long>()
    private fun wasCounted(hash: Int) = counted[hash]?.let { now() - it < 1_000 } == true
    /** Chest type a reroll was clicked on: counted once its Reroll button says "You already rerolled a chest!" (SkyHanni). */
    private var rerollType: String? = null
    private var rerollSince = 0L
    private var rerollSeen = false
    private var lastSecond = 0L

    private fun total(): DungeonProfitData {
        val data = Config.data.dungeonProfit.getOrPut(PestTracker.profileId) { DungeonProfitData() }
        fix(data)
        return data
    }

    /** Shown line for all books together (books from the Kismet list stay separate). */
    const val BOOKS_NAME = "Enchanted Books"

    @Suppress("SENSELESS_COMPARISON")
    private fun fix(data: DungeonProfitData) {
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        if (data.itemIds == null) data.itemIds = mutableMapOf()
        if (data.auctionItems == null) data.auctionItems = mutableSetOf()
        if (data.colors == null) data.colors = mutableMapOf()
        if (data.chests == null) data.chests = mutableMapOf()
        if (data.runs == null) data.runs = mutableMapOf()
    }

    private fun shown(): DungeonProfitData = if (config.showSession) session else total()

    val showingSession get() = config.showSession

    // ---------------- Reading ----------------

    private fun title(screen: Screen?): String? =
        (screen as? AbstractContainerScreen<*>)?.let { SkyBlockData.stripColor(it.title.string).trim() }

    override fun onTick(ticks: Int) {
        if (!tracking) return
        val title = title(mc.gui.screen())
        if (title != currentTitle) {
            if (currentTitle != null && chestTitle.matches(currentTitle!!)) pending.forEach { it.closed = true }
            currentTitle = title
            shownChest = null
        }
        chestTitle.matchEntire(title ?: "")?.let { m ->
            runCatching { readChest(m.groups["type"]!!.value) }
        }

        // Reroll done: the chest's Reroll button turned into "You already rerolled a chest!" (the menu may also be
        // reopened from Croesus, so up to 30 s after the click)
        rerollType?.let { type ->
            if (rerollSeen) {
                for (data in listOf(session, total())) data.kismetsUsed++
                Config.save()
                rerollType = null
            } else if (now() - rerollSince > 30_000) {
                rerollType = null
            }
        }

        // An opened chest: the menu closed (or changed) after the click without an error message
        if (pending.isNotEmpty()) {
            val iterator = pending.iterator()
            while (iterator.hasNext()) {
                val p = iterator.next()
                if (p.closed && now() - p.since > 400) {
                    commit(p.chest)
                    iterator.remove()
                } else if (now() - p.since > 5_000) {
                    iterator.remove()
                }
            }
        }

        val second = now() / 1000
        if (second != lastSecond) {
            lastSecond = second
            PriceData.tick()
            if (isDungeonScreen(title) || SkyBlockData.scoreboardLines.any { scoreboardFloor.containsMatchIn(it) }) AuctionData.tick()
        }
    }

    override fun onDataUpdate() {
        SkyBlockData.scoreboardLines.firstNotNullOfOrNull { scoreboardFloor.find(SkyBlockData.stripColor(it))?.groups?.get("floor")?.value }
            ?.let { lastScoreboardFloor = it }
    }

    override fun onChat(message: String) {
        if (!tracking) return
        // A failed reroll (no Kismet Feather): only the reroll
        if (message.contains("Kismet", ignoreCase = true) && (message.contains("don't have", ignoreCase = true) || message.contains("do not have", ignoreCase = true))) {
            rerollType = null
            return
        }
        if (failMessages.any { message.contains(it, ignoreCase = true) }) {
            // The last Open click failed (no coins / key)
            pending.removeLastOrNull()
            return
        }
        if (message.trim() == "> EXTRA STATS <") {
            val floor = lastScoreboardFloor ?: return
            for (data in listOf(session, total())) data.runs[floor] = (data.runs[floor] ?: 0L) + 1
            Config.save()
        }
    }

    override fun onWorldChange() {
        lastScoreboardFloor = null
    }

    private fun readChest(type: String) {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return
        val slots = screen.menu.slots
        val chestSize = (slots.size - 36).coerceAtLeast(0)
        val rewards = mutableListOf<Reward>()
        var coins = 0L
        var key = false
        var opened = false
        var rerolled = false
        for (i in 0 until chestSize) {
            val stack = slots[i].item
            if (stack.isEmpty) continue
            if (isRerollButton(stack)) {
                if (lore(stack).any { it.contains("already rerolled", ignoreCase = true) }) rerolled = true
                continue
            }
            if (i == OPEN_SLOT) {
                for (line in lore(stack)) {
                    coinsPattern.matchEntire(line)?.let { coins += it.groups["amount"]!!.value.replace(",", "").toLong() }
                    if (line == "Dungeon Chest Key") key = true
                    if (line.contains("Already opened", ignoreCase = true)) opened = true
                }
                continue
            }
            parseReward(stack)?.let { rewards += it }
        }
        // Opened: Hypixel keeps the menu open and the button turns into "Already opened!" - that confirms the
        // chest we clicked (before, it only counted when the menu closed within 5 s)
        if (opened) pending.filter { it.chest.type == type }.forEach { it.closed = true }
        if (rerolled && rerollType == type) rerollSeen = true
        if (opened || rewards.isEmpty()) {
            shownChest = null
            return
        }
        val hash = (listOf(type, coins, key) + rewards.map { "${it.name}x${it.amount}" }).hashCode()
        shownChest = Chest(type, rewards, coins, key, hash)
    }

    /**
     * Essence shards: the chest shows the essence without their bonus, you get it on top - for this chest only
     * ("Wither Essence x37" with 13% -> 37 + 4 = 41, rounded down).
     */
    private fun withShardBonus(essence: String, amount: Long): Long {
        val percent = when (essence) {
            "Wither" -> config.witherEssenceBonus
            "Undead" -> config.undeadEssenceBonus
            else -> 0
        }.coerceIn(0, 13)
        return amount + amount * percent / 100
    }

    private fun lore(stack: ItemStack): List<String> =
        stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() }.orEmpty()

    private fun parseReward(stack: ItemStack): Reward? {
        val name = SkyBlockData.stripColor(stack.hoverName.string).trim()
        if (name.isEmpty() || name.contains("Reroll") || name == "Close" || name == "Go Back") return null
        val color = colorOf(stack.hoverName)

        // Essence: "Wither Essence x8" (no item id)
        essencePattern.matchEntire(name)?.let { m ->
            val essence = m.groups["name"]!!.value
            val shown = m.groups["count"]!!.value.replace(",", "").toLong()
            return Reward("$essence Essence", withShardBonus(essence, shown), "ESSENCE_${essence.uppercase()}", false, color)
        }

        val id = SkyBlockData.skyBlockId(stack) ?: return null
        // Pets (Spirit): id "PET", petInfo {"type":"SPIRIT","tier":"LEGENDARY"} -> lowest BIN "SPIRIT;4"
        if (id == "PET") {
            val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: return null
            val type = petType.find(tag)?.groupValues?.get(1) ?: return null
            val tier = petTier.find(tag)?.groupValues?.get(1) ?: return null
            val tierIndex = tiers.indexOf(tier).takeIf { it >= 0 } ?: return null
            val petName = name.replace(petLevel, "")
            val rarity = tier.lowercase().replaceFirstChar(Char::uppercase)
            return Reward("$petName ($rarity)", 1, "$type;$tierIndex", true, color)
        }
        if (id == "ENCHANTED_BOOK") {
            val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: return null
            val m = enchantTag.find(tag) ?: return null
            val enchant = m.groups["name"]!!.value.uppercase()
            val level = m.groups["level"]!!.value
            val bookName = bookName(enchant, level.toInt())
            return Reward(bookName, stack.count.toLong(), "ENCHANTMENT_${enchant}_$level", false, bookColor(enchant, color))
        }

        var itemName = name
        var amount = stack.count.toLong()
        amountSuffix.matchEntire(name)?.let { m ->
            itemName = m.groups["name"]!!.value
            amount = m.groups["count"]!!.value.replace(",", "").toLong()
        }
        val shiny = itemName.startsWith("Shiny ")
        val priceId = if (shiny && !id.startsWith("SHINY_")) "SHINY_$id" else id
        return Reward(itemName, amount, priceId, isAuctionItem(stack, priceId), color)
    }

    /**
     * Book name from the enchantment id (the first lore line can be "Combinable in Anvil"):
     * INFINITE_QUIVER;6 -> "Infinite Quiver VI", ULTIMATE_ONE_FOR_ALL;1 -> "One For All I" (but "Ultimate Wise").
     */
    internal fun bookName(enchant: String, level: Int): String {
        val base = if (enchant.startsWith("ULTIMATE_") && enchant != "ULTIMATE_WISE") enchant.removePrefix("ULTIMATE_") else enchant
        val words = base.split('_').joinToString(" ") { it.lowercase().replaceFirstChar(Char::uppercase) }
        val roman = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X").getOrElse(level) { level.toString() }
        return "$words $roman"
    }

    /** Only these use lowest BIN: Handles, Necron Dye, Master Skulls, dungeon armor and weapons. */
    private fun isAuctionItem(stack: ItemStack, id: String): Boolean {
        if (id in auctionIds || id.startsWith("MASTER_SKULL_TIER_")) return true
        // Armor / weapons by id ("SHADOW_ASSASSIN_LEGGINGS") or by the rarity + type line anywhere in the lore
        // (it isn't always the last line in the reward chest)
        if (gearIdSuffixes.any { id.endsWith(it) }) return true
        return lore(stack).any { line -> rarityTypeLine.containsMatchIn(line) }
    }

    private val gearIdSuffixes = listOf("_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS", "_SWORD", "_BOW", "_STAFF", "_WAND")
    private val rarityTypeLine = Regex("\\b(?:COMMON|UNCOMMON|RARE|EPIC|LEGENDARY|MYTHIC|DIVINE|SPECIAL)\\b.*\\b(?:SWORD|LONGSWORD|BOW|HELMET|CHESTPLATE|LEGGINGS|BOOTS|DEPLOYABLE|WAND|STAFF)\\b")

    // ---------------- Opening ----------------

    // ---------------- Block Kismet Feather ----------------


    private fun shiftHeld() = dev.ice.utils.KeyUtils.shiftHeld()

    /**
     * A Shift-click is a QUICK_MOVE click, which Hypixel may ignore on menu buttons, so Shift only unlocks
     * the reroll: it stays unlocked for 3 s after Shift is released and a normal click rerolls.
     */
    private var lastShift = 0L

    private fun unlocked(): Boolean {
        if (shiftHeld()) lastShift = now()
        return now() - lastShift < 3_000L
    }

    private fun isRerollButton(stack: ItemStack) =
        !stack.isEmpty && SkyBlockData.stripColor(stack.hoverName.string).contains("Reroll", ignoreCase = true)

    /** Item in the open chest that blocks the reroll (null = reroll allowed). */
    private fun kismetBlocker(): Reward? {
        if (!config.enabled || !config.blockKismet) return null
        if (!chestTitle.matches(title(mc.gui.screen()) ?: "")) return null
        val chest = shownChest ?: return null
        val selected = config.kismetItems
        return chest.rewards.firstOrNull { reward -> selected.any { dev.ice.data.KismetItems.matches(it, reward.name) } }
    }

    /** SkyHanni-style tooltip: the reason and how to bypass. */
    private fun addKismetTooltip(stack: ItemStack, lines: MutableList<Component>) {
        if (!isRerollButton(stack)) return
        val blocker = kismetBlocker() ?: return
        lines += Component.literal("")
        lines += Component.literal("§cReroll blocked: ${blocker.color}${blocker.name}")
        lines += Component.literal(if (unlocked()) "  §eUnlocked: release Shift and click" else "  §7(Press Shift to unlock for 3s)")
    }

    private fun drawKismetBlock(screen: Screen, g: GuiGraphicsExtractor) {
        val container = screen as? AbstractContainerScreen<*> ?: return
        if (unlocked() || kismetBlocker() == null) return
        val left = leftField?.getInt(container) ?: return
        val top = topField?.getInt(container) ?: return
        val chestSize = (container.menu.slots.size - 36).coerceAtLeast(0)
        for (i in 0 until chestSize) {
            val slot = container.menu.slots[i]
            if (!isRerollButton(slot.item)) continue
            val x = left + slot.x
            val y = top + slot.y
            g.fill(x, y, x + 16, y + 16, 0xB4303030.toInt())
            g.fill(x - 1, y - 1, x + 17, y, 0xC8FF5555.toInt())
            g.fill(x - 1, y + 16, x + 17, y + 17, 0xC8FF5555.toInt())
            g.fill(x - 1, y, x, y + 16, 0xC8FF5555.toInt())
            g.fill(x + 16, y, x + 17, y + 16, 0xC8FF5555.toInt())
        }
    }

    fun register() {
        net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback.EVENT.register { stack, _, _, lines ->
            runCatching { dev.ice.utils.Perf.measure("tooltips") { addKismetTooltip(stack, lines) } }
        }
        val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            // With the background, under items and tooltips: doesn't flicker with the cursor
            ScreenEvents.afterBackground(screen).register { s, graphics, _, _, _ ->
                runCatching { dev.ice.utils.Perf.measure("menu: kismet highlight") { drawKismetBlock(s, graphics) } }
            }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                !runCatching { onClick(s, event.x(), event.y()) }.getOrDefault(false)
            }
        }
    }

    /** true = the click was on the Session / Total switch (consumed). */
    private fun onClick(screen: Screen, x: Double, y: Double): Boolean {
        if (!tracking) return false
        val container = screen as? AbstractContainerScreen<*> ?: return false
        if (!chestTitle.matches(title(container) ?: "")) return false
        val slotIndex = slotAt(container, x, y) ?: return false
        // Block Kismet Feather: cancel the reroll click (Shift = bypass)
        val clicked = container.menu.slots.getOrNull(slotIndex)?.item
        if (clicked != null && isRerollButton(clicked)) {
            if (kismetBlocker() != null && !unlocked()) return true
            // Reroll: the Kismet Feather counts as a cost once the button says it was used. Only if it didn't
            // say so already (a chest is rerolled once)
            val alreadyUsed = lore(clicked).any { it.contains("already rerolled", ignoreCase = true) }
            val type = chestTitle.matchEntire(title(container) ?: "")?.groups?.get("type")?.value
            if (!alreadyUsed && type != null) {
                rerollType = type
                rerollSince = now()
                rerollSeen = false
            }
            return false
        }
        if (slotIndex != OPEN_SLOT) return false
        // Clicked right after the menu opened: read it now instead of waiting for the next tick
        if (shownChest == null) chestTitle.matchEntire(title(container) ?: "")?.let { m -> runCatching { readChest(m.groups["type"]!!.value) } }
        val chest = shownChest ?: return false
        if (wasCounted(chest.hash) || pending.any { it.chest.hash == chest.hash }) return false
        pending += Pending(chest, now())
        return false
    }

    private fun commit(chest: Chest) {
        if (wasCounted(chest.hash)) return
        counted.entries.removeIf { now() - it.value >= 1_000 }
        counted[chest.hash] = now()
        for (data in listOf(session, total())) {
            for (reward in chest.rewards) {
                val item = dev.ice.data.ProfitIgnore.track(data.items, reward.name)
                item.amount += reward.amount
                item.timesGained++
                reward.priceId?.let { data.itemIds[reward.name] = it }
                if (reward.auction) data.auctionItems += reward.name else data.auctionItems -= reward.name
                data.colors[reward.name] = reward.color
            }
            data.coinsSpent += chest.coins
            if (chest.key) data.keysUsed++
            data.chests[chest.type] = (data.chests[chest.type] ?: 0L) + 1
        }
        Config.save()
    }

    // ---------------- Prices / summary ----------------

    fun price(data: DungeonProfitData, name: String): Double? {
        val id = data.itemIds[name] ?: PriceData.idForName(name)
        // Armor / weapons (also ones saved before they were marked): lowest BIN only, never the NPC price
        if (name in data.auctionItems || gearIdSuffixes.any { id.endsWith(it) }) {
            return AuctionData.lowestBin(id) ?: (if (id.startsWith("SHINY_")) AuctionData.lowestBin(id.removePrefix("SHINY_")) else null)
        }
        // Not on the Bazaar (Auto Recombobulator, ...): lowest BIN before the NPC price
        if (!PriceData.onBazaar(id)) AuctionData.lowestBin(id)?.let { return it }
        return PriceData.price(id, config.priceSource)
    }

    private fun keyPrice(): Double =
        PriceData.price("DUNGEON_CHEST_KEY", PriceData.Source.SELL_OFFER) ?: 0.0

    private fun kismetPrice(): Double =
        PriceData.price("KISMET_FEATHER", PriceData.Source.SELL_OFFER) ?: 0.0

    /** [auction]: priced by lowest BIN (an auction item, or not on the Bazaar), shown as the price source. */
    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?, val color: String, val auction: Boolean)

    /** The price really comes from lowest BIN (auction item, or not sold on the Bazaar). */
    private fun pricedByBin(data: DungeonProfitData, name: String): Boolean {
        val id = data.itemIds[name] ?: PriceData.idForName(name)
        if (name in data.auctionItems || gearIdSuffixes.any { id.endsWith(it) }) return true
        return !PriceData.onBazaar(id) && AuctionData.lowestBin(id) != null
    }
    class Summary(
        val entries: List<Entry>,
        val itemsValue: Double,
        val coinsSpent: Long,
        val keysUsed: Long,
        val keyCost: Double,
        val kismetsUsed: Long,
        val kismetCost: Double,
        val totalCost: Double,
        val profit: Double,
        val runs: Map<String, Long>,
        val totalRuns: Long,
        val chests: Map<String, Long>,
        val totalChests: Long,
        val perRun: Double,
    )

    fun summary(data: DungeonProfitData = shown()): Summary {
        fix(data)
        // Books are saved one by one (each with its own price) and shown together as "Enchanted Books",
        // except books chosen in Block Kismet Feather (One For All I, Thunderlord VII) and Soul Eater
        val kismetBooks = dev.ice.data.KismetItems.allItems.toSet()
        // Soul Eater books are always shown on their own line
        fun isBook(name: String) = data.itemIds[name]?.startsWith("ENCHANTMENT_") == true && name !in kismetBooks &&
            !name.startsWith("Soul Eater")
        val single = data.items.filterKeys { !isBook(it) }.map { (name, item) ->
            Entry(name, item.amount, item.timesGained, price(data, name)?.let { it * item.amount }, data.colors[name] ?: "§f", pricedByBin(data, name))
        }
        val books = data.items.filterKeys { isBook(it) }
        val bookEntry = if (books.isEmpty()) emptyList() else listOf(
            Entry(
                BOOKS_NAME,
                books.values.sumOf { it.amount },
                books.values.sumOf { it.timesGained },
                books.entries.sumOf { (name, item) -> (price(data, name) ?: 0.0) * item.amount },
                "§9",
                false,
            ),
        )
        val entries = (single + bookEntry).sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val keyCost = data.keysUsed * keyPrice()
        val kismetCost = data.kismetsUsed * kismetPrice()
        val totalCost = data.coinsSpent + keyCost + kismetCost
        val profit = itemsValue - totalCost
        val totalRuns = data.runs.values.sum()
        val floorOrder = listOf("E") + (1..7).map { "F$it" } + (1..7).map { "M$it" }
        return Summary(
            entries, itemsValue, data.coinsSpent, data.keysUsed, keyCost, data.kismetsUsed, kismetCost, totalCost, profit,
            data.runs.toList().sortedBy { floorOrder.indexOf(it.first) }.toMap(), totalRuns,
            chestTypes.mapNotNull { type -> data.chests[type]?.let { type to it } }.toMap(), data.chests.values.sum(),
            if (totalRuns > 0) profit / totalRuns else 0.0,
        )
    }

    // ---------------- Display (dungeon chests and Croesus) ----------------

    private fun isDungeonScreen(title: String?) = title != null && (chestTitle.matches(title) || croesusTitle.matches(title) || title == "Croesus")

    fun setSession(value: Boolean) {
        config.showSession = value
        Config.save()
    }

    /** Resets what is shown now (session or total). */
    fun resetShown() {
        if (config.showSession) {
            session = DungeonProfitData()
        } else {
            // Total reset also clears the session
            Config.data.dungeonProfit[PestTracker.profileId] = DungeonProfitData()
            session = DungeonProfitData()
            Config.save()
        }
    }

    // ---------------- Helpers ----------------

    private val colorCodes = mapOf(
        0x000000 to "§0", 0x0000AA to "§1", 0x00AA00 to "§2", 0x00AAAA to "§3", 0xAA0000 to "§4", 0xAA00AA to "§5",
        0xFFAA00 to "§6", 0xAAAAAA to "§7", 0x555555 to "§8", 0x5555FF to "§9", 0x55FF55 to "§a", 0x55FFFF to "§b",
        0xFF5555 to "§c", 0xFF55FF to "§d", 0xFFFF55 to "§e", 0xFFFFFF to "§f",
    )

    /** Color of the item name (first colored part, or a § code in the text). */
    /**
     * Book color like in the game: ultimate enchants pink (§d, "One For All", "Fatal Tempo"), the rest the color of
     * the book's own name (its rarity), blue when it has none.
     */
    internal fun bookColor(enchant: String, nameColor: String): String = when {
        enchant.startsWith("ULTIMATE_") -> "§d"
        nameColor != "§f" -> nameColor
        else -> "§9"
    }

    internal fun colorOf(name: Component): String {
        val raw = name.string
        colorCodePattern.find(raw)?.let { return "§" + it.groupValues[1] }
        return runCatching {
            for (part in name.toFlatList()) {
                if (part.string.isBlank()) continue
                val value = part.style.color?.value ?: continue
                return@runCatching colorCodes[value and 0xFFFFFF]
            }
            null
        }.getOrNull() ?: "§f"
    }

    private val leftField by lazy { field("leftPos") }
    private val topField by lazy { field("topPos") }

    private fun field(name: String) = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()

    internal fun slotAt(container: AbstractContainerScreen<*>, mouseX: Double, mouseY: Double): Int? {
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
