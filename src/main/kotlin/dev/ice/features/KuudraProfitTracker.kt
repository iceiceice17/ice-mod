package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.KuudraProfitData
import dev.ice.config.KuudraProfitTrackerConfig
import dev.ice.data.AuctionData
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.utils.now
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack

/**
 * Kuudra Profit Tracker (Session + Total), shown in /profit -> Kuudra. Port of IQ's KuudraProfitTracker:
 *  - chest menus "Paid Chest" / "Free Chest": the loot is in slots 9..17, "Open" is slot 31
 *    (lore "Click to open!", "Already opened!" = nothing to count), the key tier is in the lore of slot 49;
 *  - the loot is remembered when slot 31 is clicked and counted when "PAID CHEST REWARDS" /
 *    "FREE CHEST REWARDS" comes in chat;
 *  - rerolls: slot 50 (Kismet Feather, items) and slot 51 (Wheel of Fate, shard), counted on the click
 *    unless the lore says the chest / shard was already rerolled (once per menu);
 *  - runs: "[NPC] Elle: Okay adventurers, I will go and fish up Kuudra!" starts the run, "KUUDRA DOWN!" completes it,
 *    "DEFEAT" fails it; "Sending to server" / "Starting in 4 seconds..." drop an unfinished run.
 * Values (like IQ): Crimson Essence with the Kuudra pet + attribute shard bonus (rounded),
 * Kuudra armor (Aurora, Crimson, Terror, Fervor, Hollow) by salvage value
 * (108 + floor(sum over stars of (20 + 5 * star) * 0.63) Crimson Essence) or by lowest BIN,
 * books by enchantment, "X Shard" as SHARD_X, everything else Bazaar first, then lowest BIN.
 * Key cost: base coins + 2 Nether Stars + faction material (Enchanted Mycelium / Enchanted Red Sand) by tier;
 * free chests cost nothing. Prices are applied when shown, so the totals follow the market.
 * Session = since the game started (like the other trackers).
 * Nothing counts twice: a run needs its own Elle start message (the start is cleared when the run ends),
 * a chest needs its own rewards message (the clicked chest, or the chest menu open right before it) and the same
 * menu with the same loot is never counted twice,
 * a reroll counts once per menu and not when the button says it was already used.
 */
object KuudraProfitTracker : Listener {
    private val config: KuudraProfitTrackerConfig get() = Config.profitTrackers.kuudra
    /** Turned on, and not on the Hypixel Alpha network (test server: nothing is tracked there). */
    private val tracking get() = config.enabled && !SkyBlockData.isAlpha

    private const val BUY_SLOT = 31
    private const val INFO_SLOT = 49
    private const val REROLL_SLOT = 50
    private const val SHARD_REROLL_SLOT = 51

    /** IQ ChestKeyType: base coins and faction material amount per key tier. */
    enum class KeyTier(val display: String, val coins: Double, val material: Int) {
        BASIC("Basic", 160_000.0, 2),
        HOT("Hot", 320_000.0, 4),
        BURNING("Burning", 600_000.0, 16),
        FIERY("Fiery", 1_200_000.0, 40),
        INFERNAL("Infernal", 2_400_000.0, 80),
    }

    private val nameToId = mapOf(
        "CRIMSON ESSENCE" to "ESSENCE_CRIMSON",
        "KUUDRA TEETH" to "KUUDRA_TEETH",
        "KISMET FEATHER" to "KISMET_FEATHER",
        "WHEEL OF FATE" to "WHEEL_OF_FATE",
    )
    private val armorId = Regex("^(?:AURORA|CRIMSON|TERROR|FERVOR|HOLLOW)_(?:HELMET|CHESTPLATE|LEGGINGS|BOOTS)$")
    private val gearIdSuffixes = listOf("_HELMET", "_CHESTPLATE", "_LEGGINGS", "_BOOTS", "_SWORD", "_BOW", "_STAFF", "_WAND")
    private val amountSuffix = Regex("^(?<name>.+?) x(?<count>[\\d,]+)$")
    private val enchantTag = Regex("enchantments:\\{\"?(?<name>[a-z_]+)\"?:(?<level>\\d+)")

    private const val ELLE_START = "[NPC] Elle: Okay adventurers, I will go and fish up Kuudra!"

    // ---------------- State ----------------

    private class Reward(val name: String, val amount: Long, val priceId: String?, val color: String)

    private class Chest(val paid: Boolean, val key: KeyTier?, val rewards: List<Reward>, val menuId: Int) {
        val hash = (listOf(paid, key) + rewards.map { "${it.name}x${it.amount}" }).hashCode()
    }

    private var session = KuudraProfitData()
    /** Chests counted lately ("menu id:loot hash" -> time): one menu is never counted twice. */
    private val counted = HashMap<String, Long>()
    /**
     * The chest menu open now (read every few ticks): used when the "Open" click wasn't seen
     * (another mod took the click, a fast click before the menu was hooked...).
     */
    private var lastSeen: Chest? = null
    private var lastSeenAt = 0L
    private var pending: Chest? = null
    private var pendingSince = 0L
    /** Menus (container id) whose item / shard reroll was already counted. */
    private var rerolledMenu = -1
    private var shardRerolledMenu = -1
    private var runStart = 0L
    private var lastSecond = 0L

    private fun total(): KuudraProfitData {
        val data = Config.data.kuudraProfit.getOrPut(PestTracker.profileId) { KuudraProfitData() }
        fix(data)
        return data
    }

    @Suppress("SENSELESS_COMPARISON")
    private fun fix(data: KuudraProfitData) {
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        if (data.itemIds == null) data.itemIds = mutableMapOf()
        if (data.colors == null) data.colors = mutableMapOf()
        if (data.keys == null) data.keys = mutableMapOf()
    }

    private fun shown(): KuudraProfitData = if (config.showSession) session else total()

    val showingSession get() = config.showSession

    fun setSession(value: Boolean) {
        config.showSession = value
        Config.save()
    }

    /** Resets what is shown now; a total reset also clears the session. */
    fun resetShown() {
        session = KuudraProfitData()
        if (!config.showSession) {
            Config.data.kuudraProfit[PestTracker.profileId] = KuudraProfitData()
            Config.save()
        }
    }

    private fun modify(block: (KuudraProfitData) -> Unit) {
        block(session)
        block(total())
        Config.save()
    }

    // ---------------- Events ----------------

    private fun title(screen: Screen?): String? =
        (screen as? AbstractContainerScreen<*>)?.let { SkyBlockData.stripColor(it.title.string).trim() }

    private fun chestType(title: String?): Boolean? {
        val lower = title?.lowercase() ?: return null
        return when {
            lower.contains("paid chest") -> true
            lower.contains("free chest") -> false
            else -> null
        }
    }

    override fun onTick(ticks: Int) {
        if (!tracking) return
        if (pending != null && now() - pendingSince > 15_000) pending = null
        if (ticks % 4 == 0) {
            val container = mc.gui.screen() as? AbstractContainerScreen<*>
            val paid = chestType(title(container))
            if (container != null && paid != null) {
                runCatching { readChest(container, paid) }.getOrNull()?.let { lastSeen = it; lastSeenAt = now() }
            }
        }
        val second = now() / 1000
        if (second == lastSecond) return
        lastSecond = second
        if (chestType(title(mc.gui.screen())) != null) {
            PriceData.tick()
            AuctionData.tick()
        }
    }

    override fun onChat(message: String) {
        if (!tracking) return
        val trimmed = message.trim()
        when {
            message.contains("PAID CHEST REWARDS") || message.contains("FREE CHEST REWARDS") -> {
                // The clicked chest, else the chest menu that was open a moment ago
                val chest = pending ?: lastSeen?.takeIf { now() - lastSeenAt < 10_000 } ?: return
                pending = null
                lastSeen = null
                commit(chest)
            }
            message.contains(ELLE_START) -> runStart = now()
            trimmed == "KUUDRA DOWN!" -> endRun(failed = false)
            trimmed == "DEFEAT" -> endRun(failed = true)
            // A new attempt / leaving before the end: the unfinished run doesn't count
            message.contains("Sending to server") || message.contains("Starting in 4 seconds...") -> runStart = 0L
        }
    }

    override fun onWorldChange() {
        runStart = 0L
    }

    private fun endRun(failed: Boolean) {
        val start = runStart.takeIf { it > 0 } ?: return
        runStart = 0L
        val millis = now() - start
        modify { data ->
            data.runs++
            if (failed) data.failedRuns++
            data.totalRunMillis += millis
            if (!failed && (data.bestRunMillis <= 0 || millis < data.bestRunMillis)) data.bestRunMillis = millis
        }
    }

    fun register() {
        val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                runCatching { onClick(s, event.x(), event.y()) }
                true
            }
        }
    }

    /** Only reads the menu: the click always goes through. */
    private fun onClick(screen: Screen, x: Double, y: Double) {
        if (!tracking) return
        val container = screen as? AbstractContainerScreen<*> ?: return
        val paid = chestType(title(container)) ?: return
        val slotIndex = DungeonProfitTracker.slotAt(container, x, y) ?: return
        val slots = container.menu.slots
        val stack = slots.getOrNull(slotIndex)?.item ?: return
        if (isOpened(stack)) return
        val menuId = container.menu.containerId
        when (slotIndex) {
            REROLL_SLOT -> if (rerolledMenu != menuId && canReroll(stack, "rerolled this chest")) {
                rerolledMenu = menuId
                modify { it.rerolls++ }
            }
            SHARD_REROLL_SLOT -> if (shardRerolledMenu != menuId && canReroll(stack, "rerolled this shard")) {
                shardRerolledMenu = menuId
                modify { it.shardRerolls++ }
            }
            BUY_SLOT -> {
                // Empty right after a fast click (slot not synced yet) still counts, like IQ
                if (!stack.isEmpty && lore(stack).none { it.contains("Click to open!") }) return
                pending = readChest(container, paid) ?: lastSeen?.takeIf { it.menuId == menuId } ?: return
                pendingSince = now()
            }
        }
    }

    /** The chest in [container] (null = no loot shown, or already opened). */
    private fun readChest(container: AbstractContainerScreen<*>, paid: Boolean): Chest? {
        val slots = container.menu.slots
        val buy = slots.getOrNull(BUY_SLOT)?.item
        if (buy != null && isOpened(buy)) return null
        val free = !paid || (buy != null && lore(buy).any { it.lowercase().contains("free") })
        val rewards = (9..17).mapNotNull { i -> slots.getOrNull(i)?.item?.takeIf { !it.isEmpty }?.let(::parseReward) }
        if (rewards.isEmpty()) return null
        return Chest(!free, if (free) null else keyTier(slots.getOrNull(INFO_SLOT)?.item), rewards, container.menu.containerId)
    }

    private fun lore(stack: ItemStack): List<String> =
        stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() }.orEmpty()

    private fun isOpened(stack: ItemStack): Boolean = !stack.isEmpty && lore(stack).any {
        it.contains("Already opened!") || it.contains("Chest already opened!") || it.contains("You have already opened a chest!")
    }

    private fun canReroll(stack: ItemStack, blocked: String): Boolean {
        if (stack.isEmpty || !SkyBlockData.stripColor(stack.hoverName.string).contains("reroll", ignoreCase = true)) return false
        return lore(stack).none { it.contains(blocked, ignoreCase = true) }
    }

    /** Key tier from the info item: the lore line with "Kuudra" ("Infernal Kuudra Key"...). */
    private fun keyTier(info: ItemStack?): KeyTier? {
        if (info == null || info.isEmpty) return null
        for (line in lore(info)) {
            val lower = line.lowercase()
            if (!lower.contains("kuudra")) continue
            when {
                lower.contains("infernal") -> return KeyTier.INFERNAL
                lower.contains("fiery") -> return KeyTier.FIERY
                lower.contains("burning") -> return KeyTier.BURNING
                lower.contains("hot") -> return KeyTier.HOT
                lower.contains("basic") -> return KeyTier.BASIC
            }
        }
        return null
    }

    /** "Cinderbat Shard" -> SHARD_CINDER_BAT (NEU attribute_shards), else SHARD_ + the name with underscores. */
    private fun shardId(name: String): String {
        val base = name.trim().removeSuffix(" Shard").removeSuffix(" Shards").trim()
        return dev.ice.data.NeuItems.shardBazaarId(base) ?: ("SHARD_" + base.uppercase().replace(" ", "_"))
    }

    private fun parseReward(stack: ItemStack): Reward? {
        val raw = SkyBlockData.stripColor(stack.hoverName.string).trim()
        if (raw.isEmpty()) return null
        val color = DungeonProfitTracker.colorOf(stack.hoverName)
        var name = raw
        var amount = stack.count.toLong()
        amountSuffix.matchEntire(raw)?.let { m ->
            name = m.groups["name"]!!.value
            amount = m.groups["count"]!!.value.replace(",", "").toLongOrNull() ?: amount
        }
        val id = SkyBlockData.skyBlockId(stack)
        if (id == "ENCHANTED_BOOK") {
            val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: return null
            val m = enchantTag.find(tag) ?: return null
            val enchant = m.groups["name"]!!.value.uppercase()
            val level = m.groups["level"]!!.value
            return Reward(DungeonProfitTracker.bookName(enchant, level.toInt()), stack.count.toLong(), "ENCHANTMENT_${enchant}_$level", DungeonProfitTracker.bookColor(enchant, color))
        }
        val upper = name.uppercase()
        // "Lava Leech Shard" -> SHARD_LAVA_LEECH (the Bazaar id), unless the item has its own Bazaar id
        val shardId = if (upper.endsWith(" SHARD")) shardId(name) else null
        val priceId = when {
            shardId != null && (id == null || !PriceData.onBazaar(id)) -> shardId
            id != null -> id
            else -> nameToId.entries.firstOrNull { upper.contains(it.key) }?.value
        }
        if (priceId == "ESSENCE_CRIMSON") {
            // IQ: the pet and attribute bonus come on top of what the chest shows
            val bonus = (config.petBonus + config.attributeBonusTenths / 10.0) / 100.0
            return Reward("Crimson Essence", amount + Math.round(amount * bonus), priceId, "§d")
        }
        return Reward(name, amount, priceId, color)
    }

    private fun commit(chest: Chest) {
        val key = "${chest.menuId}:${chest.hash}"
        counted.entries.removeIf { now() - it.value > 60_000 }
        if (key in counted) return
        counted[key] = now()
        modify { data ->
            for (reward in chest.rewards) {
                val item = dev.ice.data.ProfitIgnore.track(data.items, reward.name)
                item.amount += reward.amount
                item.timesGained++
                reward.priceId?.let { data.itemIds[reward.name] = it }
                data.colors[reward.name] = reward.color
                if (reward.priceId == "ESSENCE_CRIMSON") data.essence += reward.amount
            }
            if (chest.paid) {
                data.paidChests++
                chest.key?.let { data.keys[it.display] = (data.keys[it.display] ?: 0L) + 1 }
            } else {
                data.freeChests++
            }
        }
    }

    // ---------------- Prices / summary ----------------

    private fun bazaarOrBin(id: String): Double? {
        if (PriceData.onBazaar(id)) return PriceData.price(id, config.priceSource)
        AuctionData.lowestBin(id)?.let { return it }
        // Gear is never worth its NPC price
        if (gearIdSuffixes.any { id.endsWith(it) }) return null
        return PriceData.price(id, config.priceSource)
    }

    /** Crimson Essence from salvaging Kuudra armor with [stars] (IQ SalvageValueCalculator). */
    private fun salvageEssence(stars: Int): Int {
        var starCost = 0
        for (star in 1..stars) starCost += 20 + star * 5
        return 108 + Math.floor(starCost * 0.63).toInt()
    }

    /** Price of one [name]. */
    fun price(data: KuudraProfitData, name: String): Double? {
        var id = data.itemIds[name] ?: PriceData.idForName(name)
        // Shards saved with a guessed id ("SHARD_CINDERBAT"): the real Bazaar id from NEU
        if (id.startsWith("SHARD_") && !PriceData.onBazaar(id) && name.endsWith(" Shard")) {
            val real = shardId(name)
            if (real != id) { data.itemIds[name] = real; id = real }
        }
        if (armorId.matches(id) && config.armorValue == "Salvage") {
            val essence = bazaarOrBin("ESSENCE_CRIMSON") ?: return null
            return essence * salvageEssence(name.count { it == '✪' })
        }
        return bazaarOrBin(id)
    }

    fun keyPrice(tier: KeyTier): Double {
        val star = bazaarOrBin("NETHER_STAR") ?: 0.0
        val material = bazaarOrBin(if (config.faction == "Barbarian") "ENCHANTED_RED_SAND" else "ENCHANTED_MYCELIUM") ?: 0.0
        return tier.coins + 2 * star + tier.material * material
    }

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?, val color: String, val salvage: Boolean)

    class Summary(
        val entries: List<Entry>,
        val itemsValue: Double,
        val keyCost: Double,
        val keys: Map<String, Long>,
        val rerollCost: Double,
        val rerolls: Long,
        val shardRerolls: Long,
        val profit: Double,
        val runs: Long,
        val failedRuns: Long,
        val avgRunMillis: Long,
        val bestRunMillis: Long,
        val totalRunMillis: Long,
        val perHour: Double,
        val perChest: Double,
        val paidChests: Long,
        val freeChests: Long,
        val essence: Long,
    )

    fun summary(data: KuudraProfitData = shown()): Summary {
        fix(data)
        val entries = data.items.map { (name, item) ->
            val id = data.itemIds[name] ?: PriceData.idForName(name)
            // Ultimate books saved before 4.3.9 were all blue
            val color = if (id.startsWith("ENCHANTMENT_ULTIMATE_")) "§d" else data.colors[name] ?: "§f"
            Entry(name, item.amount, item.timesGained, price(data, name)?.let { it * item.amount }, color,
                armorId.matches(id) && config.armorValue == "Salvage")
        }.sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val keyCost = data.keys.entries.sumOf { (tier, count) ->
            (KeyTier.entries.firstOrNull { it.display == tier }?.let(::keyPrice) ?: 0.0) * count
        }
        val rerollCost = data.rerolls * (bazaarOrBin("KISMET_FEATHER") ?: 0.0) + data.shardRerolls * (bazaarOrBin("WHEEL_OF_FATE") ?: 0.0)
        val profit = itemsValue - keyCost - rerollCost
        val chests = data.paidChests + data.freeChests
        val keyOrder = KeyTier.entries.map { it.display }
        return Summary(
            entries, itemsValue, keyCost, data.keys.toList().sortedBy { keyOrder.indexOf(it.first) }.toMap(), rerollCost,
            data.rerolls, data.shardRerolls, profit, data.runs, data.failedRuns,
            if (data.runs > 0) data.totalRunMillis / data.runs else 0L, data.bestRunMillis, data.totalRunMillis,
            if (data.totalRunMillis > 0) profit * 3_600_000.0 / data.totalRunMillis else 0.0,
            if (chests > 0) profit / chests else 0.0,
            data.paidChests, data.freeChests, data.essence,
        )
    }
}
