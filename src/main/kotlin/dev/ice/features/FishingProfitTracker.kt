package dev.ice.features

import dev.ice.utils.DropGuard
import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.FishingProfitData
import dev.ice.config.FishingProfitTrackerConfig
import dev.ice.data.AuctionData
import dev.ice.data.FishingItems
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.utils.addSeparators
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.world.item.ItemStack

/**
 * Fishing Profit Tracker (like SkyHanni FishingProfitTracker), one tracker per island: Backwater Bayou, Lotus Atoll,
 * Torrhus Canyon, Galatea, Crimson Isle, Jerry's Workshop, Crystal Hollows, Hub, Spider's Den. Counted while fishing,
 * like SkyHanni IsFishingDetection: within 10 blocks of your last cast (2 min), a cast in the last 5 s, within 10 blocks
 * of where sea creatures were around you (2 min), or sea creatures within loot share range:
 *  - items: fishing items (SkyHanni's FishingProfitItems list: sea creature drops, treasure, trophy fish...) that
 *    land in your inventory or sacks ("[Sacks] +N items"), and RARE DROP! messages of those items only;
 *  - dyes: "WOW! <you> found an Aquamarine Dye!";
 *  - shards (go to the Hunting Box, so from chat): "You caught x2 Bayou Biter Shards!" (sea creatures),
 *    "GOOD CATCH! You caught Water Snake Shard x3!" (treasure), "CHARM! You charmed ... and received 2 ... Shards!", loot share;
 *  - coins: "GOOD CATCH! You caught 36,064 Coins!";
 *  - mob kill coins: purse gain (scoreboard) while fishing with no menu open for 2 s (SkyHanni PurseApi GAIN_MOB_KILL),
 *    minus the fished coins, which also land in the purse;
 *  - catches: your sea creatures (double hook = 2) and treasure catches.
 * Shown in a HUD while fishing and in /profit -> Fishing. Items not on the Bazaar are priced by lowest BIN.
 */
object FishingProfitTracker : HudFeature, dev.ice.render.InventoryHud.Overlay {
    private val config: FishingProfitTrackerConfig get() = Config.profitTrackers.fishing
    private val tracking get() = config.enabled && !SkyBlockData.isAlpha

    override val label = "Fishing Profit Tracker"
    override val position get() = config.position
    override val defaultPosition get() = FishingProfitTrackerConfig.DEFAULT_POSITION

    /** Island -> short name for the /profit buttons. */
    val islands = linkedMapOf(
        "Backwater Bayou" to "Bayou", "Lotus Atoll" to "Lotus", "Torrhus Canyon" to "Torrhus", "Galatea" to "Galatea",
        "Crimson Isle" to "Crimson", "Jerry's Workshop" to "Jerry", "Crystal Hollows" to "Hollows", "Hub" to "Hub",
        "Spider's Den" to "Spider",
    )

    /** The tracker island where you are (Moonglade Marsh = Galatea), null = none of them. */
    private fun islandHere(): String? {
        val island = SkyBlockData.stableIsland ?: return null
        if (island.equals("Moonglade Marsh", ignoreCase = true)) return "Galatea"
        return islands.keys.firstOrNull { it.equals(island, ignoreCase = true) }
    }

    private fun now() = System.currentTimeMillis()

    // SkyHanni IsFishingDetection
    private var lastHookId = -1
    private var castPos: net.minecraft.world.phys.Vec3? = null
    private var castAt = 0L
    private var lastInAreaAt = 0L
    private var killPos: net.minecraft.world.phys.Vec3? = null
    private var killAt = 0L
    private var isFishing = false

    private fun fishing() = isFishing

    /** Worked out every tick (SkyHanni IsFishingDetection.testIsFishing). */
    private fun updateFishing(player: net.minecraft.client.player.LocalPlayer) {
        // Nothing to look for off the tracker islands (dungeons included)
        if (islandHere() == null) {
            isFishing = false
            return
        }
        val time = now()
        // The bobber landed in water / lava: where you cast
        val hook = player.fishing
        if (hook != null && hook.id != lastHookId && (hook.isInWater || hook.isInLava)) {
            lastHookId = hook.id
            castPos = player.position()
            castAt = time
        }
        val inCastArea = time - castAt < 120_000 && castPos?.let { it.distanceToSqr(player.position()) < 100.0 } == true
        if (inCastArea) lastInAreaAt = time
        val level = mc.level
        // Sea creatures within 5 blocks while near your cast: where you kill them counts too
        if (level != null && time - lastInAreaAt < 5_000 && ticks % 10 == 0) {
            val near = level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand::class.java, player.boundingBox.inflate(5.0)) { SeaCreatureFeatures.isSeaCreatureTag(it) }
            if (near.isNotEmpty()) {
                killPos = player.position()
                killAt = time
            }
        }
        val inKillArea = time - killAt < 120_000 && killPos?.let { it.distanceToSqr(player.position()) < 100.0 } == true
        // Sea creatures within loot share range (30 blocks)
        val lootShare = level != null && ticks % 20 == 0 &&
            level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand::class.java, player.boundingBox.inflate(30.0)) { SeaCreatureFeatures.isSeaCreatureTag(it) }.isNotEmpty()
        if (ticks % 20 == 0) nearSeaCreatures = lootShare
        // Only after your own cast in the last 3 minutes: sea creatures of other players nearby (lava fishers next to a
        // slayer spot...) don't turn the tracker on while you do something else
        val castRecently = castAt > 0 && time - castAt < 180_000
        isFishing = castRecently && (inCastArea || time - castAt < 5_000 || inKillArea || nearSeaCreatures)
    }

    private var ticks = 0
    private var nearSeaCreatures = false

    /** The island to count for now, null = not fishing on a tracker island. */
    private fun activeIsland(): String? = if (tracking && fishing()) islandHere() else null

    // ---------------- Data ----------------

    private val sessions = HashMap<String, FishingProfitData>()

    private fun totals(): MutableMap<String, FishingProfitData> =
        Config.data.fishingProfit.getOrPut(PestTracker.profileId) { mutableMapOf() }

    @Suppress("SENSELESS_COMPARISON")
    private fun fix(data: FishingProfitData): FishingProfitData {
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        if (data.itemIds == null) data.itemIds = mutableMapOf()
        if (data.mobs == null) data.mobs = mutableMapOf()
        return data
    }

    private fun total(island: String) = fix(totals().getOrPut(island) { FishingProfitData() })
    private fun session(island: String) = sessions.getOrPut(island) { FishingProfitData() }

    fun shown(island: String): FishingProfitData = if (config.showSession) session(island) else total(island)

    val showingSession get() = config.showSession

    fun setSession(value: Boolean) {
        config.showSession = value
        Config.save()
    }

    fun resetShown(island: String) {
        sessions[island] = FishingProfitData()
        if (!config.showSession) {
            totals()[island] = FishingProfitData()
            Config.save()
        }
    }

    /** Island to show: where you fish, else the one picked in /profit. */
    fun currentIsland(): String = activeIsland() ?: config.selectedIsland.takeIf { it in islands } ?: islands.keys.first()

    private fun modify(island: String, block: (FishingProfitData) -> Unit) {
        block(session(island))
        block(total(island))
        Config.save()
    }

    private fun addItem(island: String, name: String, id: String, amount: Long) {
        modify(island) { data ->
            val item = dev.ice.data.ProfitIgnore.track(data.items, name)
            item.amount += amount
            item.timesGained++
            data.itemIds[name] = id
        }
    }

    // ---------------- Chat + pickups (each drop is seen once) ----------------

    private val fromChat = HashMap<String, Pair<Long, Long>>()
    private val fromPickup = HashMap<String, Pair<Long, Long>>()

    private fun consume(counted: HashMap<String, Pair<Long, Long>>, name: String, amount: Long): Long {
        val (pending, time) = counted[name] ?: return amount
        if (now() - time > 15_000) { counted.remove(name); return amount }
        val used = minOf(pending, amount)
        if (pending - used <= 0) counted.remove(name) else counted[name] = (pending - used) to time
        return amount - used
    }

    private fun remember(counted: HashMap<String, Pair<Long, Long>>, name: String, amount: Long) {
        counted[name] = ((counted[name]?.takeIf { now() - it.second <= 15_000 }?.first ?: 0L) + amount) to now()
    }

    private fun addFromChat(island: String, name: String, id: String, amount: Long) {
        val left = consume(fromPickup, name, amount)
        if (left > 0) {
            addItem(island, name, id, left)
            remember(fromChat, name, left)
        }
    }

    private fun addFromPickup(island: String, name: String, id: String, amount: Long) {
        val left = consume(fromChat, name, amount)
        if (left > 0) {
            addItem(island, name, id, left)
            remember(fromPickup, name, left)
        }
    }

    // ---------------- Chat ----------------

    private val coinsCatch = Regex("(?:GOOD|GREAT|OUTSTANDING) CATCH! You (?:caught|found)(?: an?)? ([\\d,]+) Coins")
    private val treasureCatch = Regex("(?:GOOD|GREAT|OUTSTANDING) CATCH! You (?:found|caught) .+")
    private val treasureShard = Regex("(?:GOOD|GREAT|OUTSTANDING) CATCH! You caught(?: an?)? (.+?) Shard(?: x(\\d+))?!")
    private val caughtShards = Regex("^You caught(?: an?)?(?: x(\\d+))? (.+?) Shards?!$")
    /** "CHARM! You charmed the The Loch Emperor and received 2 Loch Emperor Shards!" (SkyHanni AttributeShardsData). */
    private val charmShard = Regex("^CHARM! You charmed (?:the )?.+? and received (?:an?|(\\d+)) (.+?) Shards?!$")
    private val lootShareShard = Regex("^LOOT SHARE!? You received (?:an?|(\\d+)x?) (.+?) Shards? (?:for assisting .*|from .*)!$")
    private val rareDrop = Regex(
        "^(?:RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|RNGESUS INCARNATE) DROP!\\s+\\(?(?:([\\d,]+)x )?(?:Enchanted Book \\()?(.+?)\\)?\\)?(?:\\s+\\(\\+[\\d,.]+\\S? Magic Find\\))?\\s*$",
    )
    private val dyeFound = Regex("^(?:WOW|SUPER WOW)! (.+?) (?:found|lootshared)(?: an?)? (.+? Dye)(?: #\\d+)?!.*$")

    override fun onChat(message: String) {
        val island = activeIsland() ?: return
        val text = message.trim()
        coinsCatch.find(text)?.let { m ->
            val amount = m.groupValues[1].replace(",", "").toLong()
            modify(island) { it.coins += amount; it.catches++ }
            excludeFromPurse(amount.toDouble())
            return
        }
        treasureShard.find(text)?.let { m ->
            val name = m.groupValues[1] + " Shard"
            addFromChat(island, name, PriceData.idForName(name), m.groupValues[2].toLongOrNull() ?: 1L)
            modify(island) { it.catches++ }
            return
        }
        if (treasureCatch.containsMatchIn(text)) {
            // The item itself comes in through the inventory / sacks
            modify(island) { it.catches++ }
            return
        }
        (caughtShards.matchEntire(text) ?: charmShard.matchEntire(text) ?: lootShareShard.matchEntire(text))?.let { m ->
            val shard = m.groupValues[2] + " Shard"
            addFromChat(island, shard, PriceData.idForName(shard), m.groupValues[1].toLongOrNull() ?: 1L)
            return
        }
        rareDrop.matchEntire(text)?.let { m ->
            val name = m.groupValues[2].trim()
            val id = PriceData.idForName(name)
            // Only fishing drops: on the fishing list (books also as "ULTIMATE_..."), or a Rare Drops item (sea creature loot)
            if (!FishingItems.counts(id) && !FishingItems.counts("ULTIMATE_$id") && RareDrops.find(name) == null) return
            addFromChat(island, name, id, m.groupValues[1].replace(",", "").toLongOrNull() ?: 1L)
            return
        }
        dyeFound.matchEntire(text)?.let { m ->
            val me = mc.player?.gameProfile?.name() ?: return
            if (m.groupValues[1].split(' ').lastOrNull() != me) return
            val dye = m.groupValues[2]
            val id = PriceData.dyeId(dye) ?: PriceData.idForName(dye)
            // Only fishing dyes (Aquamarine, Carmine, Iceberg, Treasure...)
            if (!FishingItems.counts(id)) return
            addFromChat(island, dye, id, 1L)
        }
    }

    /** From [SeaCreatureFeatures]: one of your sea creatures was caught. */
    fun onSeaCreature(name: String, dh: Boolean) {
        val island = activeIsland() ?: return
        val count = if (dh) 2L else 1L
        modify(island) {
            it.catches += count
            it.mobs.merge(name, count, Long::plus)
        }
    }

    private val sackLine = Regex("\\+([\\d,]+) ([^\\n(]+?) \\(([^)\\n]+)\\)")

    /** "[Sacks] +N items": the fishing items in its hover text. */
    fun onChatComponent(message: Component) {
        val island = activeIsland() ?: return
        if (!message.string.startsWith("[Sacks]")) return
        val parts = runCatching { message.toFlatList() }.getOrNull().orEmpty() + message
        val added = parts.firstNotNullOfOrNull { part ->
            (part.style.hoverEvent as? HoverEvent.ShowText)?.value()?.string
                ?.let { SkyBlockData.stripColor(it) }?.takeIf { it.trimStart().startsWith("Added") }
        } ?: return
        for (m in sackLine.findAll(added)) {
            val name = m.groupValues[2].trim()
            // Supercrafted into the sacks / moved around in a Sack menu: not a catch
            if (dev.ice.utils.ItemGainGuard.sackGainIgnored(name)) continue
            val id = PriceData.idForName(name)
            if (!FishingItems.counts(id)) continue
            addFromPickup(island, name, id, m.groupValues[1].replace(",", "").toLongOrNull() ?: continue)
        }
    }

    // ---------------- Inventory ----------------

    private val petTiers = listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC")
    private val petTypePattern = Regex("\\\\*\"type\\\\*\":\\\\*\"([A-Z_]+)")
    private val petTierPattern = Regex("\\\\*\"tier\\\\*\":\\\\*\"([A-Z_]+)")
    private val enchantPattern = Regex("enchantments:\\{([a-z_]+):(\\d+)")
    private val amountSuffix = Regex(" x\\d+$")
    private val petLevel = Regex("^\\[Lvl \\d+] ")

    /** Price / list id and display name of [stack] (pets "GUARDIAN;4", books "CHARM;1"), null = no SkyBlock item. */
    private fun idAndName(stack: ItemStack): Pair<String, String>? {
        val id = SkyBlockData.skyBlockId(stack) ?: return null
        val plain = SkyBlockData.stripColor(stack.hoverName.string).replace(amountSuffix, "").trim()
        return when (id) {
            "PET" -> {
                val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: return null
                val type = petTypePattern.find(tag)?.groupValues?.get(1) ?: return null
                val tier = petTierPattern.find(tag)?.groupValues?.get(1) ?: return null
                val index = petTiers.indexOf(tier).takeIf { it >= 0 } ?: return null
                "$type;$index" to (plain.replace(petLevel, "") + " (" + tier.lowercase().replaceFirstChar(Char::uppercase) + ")")
            }
            "ENCHANTED_BOOK" -> {
                val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: return null
                val m = enchantPattern.find(tag) ?: return null
                "${m.groupValues[1].uppercase()};${m.groupValues[2]}" to plain
            }
            else -> id to plain
        }
    }

    private var inventoryCounts: Map<String, Int>? = null
    private var wornCounts: Map<String, Int> = emptyMap()
    private val dropGuard = DropGuard()
    private val names = HashMap<String, String>()
    private var lastSecond = 0L

    override fun onTick(ticks: Int) {
        if (!tracking) return
        val player = mc.player ?: return
        this.ticks = ticks
        updateFishing(player)
        val island = activeIsland()
        if (island == null) {
            inventoryCounts = null
            return
        }
        val second = now() / 1000
        if (second != lastSecond) {
            lastSecond = second
            AuctionData.tick()
            // Fishing time for profit per hour (saved with the next change, or every 30 s)
            session(island).seconds++
            total(island).seconds++
            if (second % 30 == 0L) Config.save()
        }
        if (ticks % 10 != 0) return
        // Inventory difference (no menu open: items moved from chests / storage don't count)
        val counts = HashMap<String, Int>()
        // Armor / offhand (slots 36-40): an item taken off into the inventory isn't a new one (SkyHanni)
        val worn = HashMap<String, Int>()
        val inventory = player.inventory
        for (i in 0 until 41.coerceAtMost(inventory.containerSize)) {
            val stack = inventory.getItem(i)
            if (stack.isEmpty) continue
            val (id, name) = idAndName(stack) ?: continue
            if (!FishingItems.counts(id)) continue
            names[id] = name
            (if (i < 36) counts else worn).merge(id, stack.count, Int::plus)
        }
        val previous = inventoryCounts
        val previousWorn = wornCounts
        inventoryCounts = counts
        wornCounts = worn
        if (previous == null) return
        val screen = mc.gui.screen()
        val countable = dropGuard.countable(screen)
        // Crafted / compacted: the ingredient went away and the result appeared in the same scan - not a drop
        val crafted = dev.ice.utils.DropGuard.crafted(previous, counts)
        // Dropped items: picking them up again is not a new drop
        if (dev.ice.utils.DropGuard.canDrop(screen)) {
            for ((id, before) in previous) {
                // Put on as armor: not dropped
                val putOn = ((worn[id] ?: 0) - (previousWorn[id] ?: 0)).coerceAtLeast(0)
                val lostNow = before - (counts[id] ?: 0) - putOn
                // Used up by a craft, not dropped
                if (crafted.any { it.contains(id, ignoreCase = true) }) continue
                if (lostNow > 0) dropGuard.lost(id, lostNow.toLong())
            }
        }
        if (!countable) return
        for ((id, count) in counts) {
            val takenOff = ((previousWorn[id] ?: 0) - (worn[id] ?: 0)).coerceAtLeast(0)
            val gained = count - (previous[id] ?: 0) - takenOff
            if (gained <= 0 || id in crafted || dev.ice.utils.ItemGainGuard.inventoryGainIgnored(names[id] ?: id)) continue
            val left = dropGuard.consume(id, gained.toLong())
            if (left > 0) addFromPickup(island, names[id] ?: id, id, left)
        }
    }

    // ---------------- Mob kill coins ----------------

    private val pursePattern = Regex("^\\s*(?:Purse|Piggy): ([\\d,]+(?:\\.\\d+)?)")
    private var lastPurse = -1.0
    private var screenClosedAt = 0L
    /** Purse gain waiting 2 s for a "GOOD CATCH! ... Coins!" message (chat and scoreboard come in any order). */
    private var pendingGain = 0.0
    private var pendingAt = 0L
    private var pendingIsland: String? = null
    /** Fished coins whose purse gain has not arrived yet. */
    private var catchCredit = 0.0
    private var catchCreditAt = 0L

    private fun excludeFromPurse(amount: Double) {
        if (pendingGain > 0) {
            val used = minOf(pendingGain, amount)
            pendingGain -= used
            if (amount > used) { catchCredit += amount - used; catchCreditAt = now() }
        } else {
            catchCredit += amount
            catchCreditAt = now()
        }
    }

    private fun flushPending(force: Boolean) {
        if (pendingGain <= 0) return
        if (!force && now() - pendingAt < 2_000) return
        val island = pendingIsland
        val coins = pendingGain.toLong()
        pendingGain = 0.0
        if (island != null && coins > 0) modify(island) { it.mobCoins += coins }
    }

    override fun onDataUpdate() {
        if (!tracking) return
        if (mc.gui.screen() != null) screenClosedAt = now()
        flushPending(false)
        val purse = SkyBlockData.scoreboardLines.firstNotNullOfOrNull { line ->
            pursePattern.find(line)?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
        } ?: return
        var diff = purse - lastPurse
        val previous = lastPurse
        lastPurse = purse
        if (previous < 0 || diff <= 1.0) return
        val island = activeIsland() ?: return
        // Like SkyHanni: no menu open (and none closed in the last 2 s), not a dice roll / huge transfer
        if (mc.gui.screen() != null || now() - screenClosedAt < 2_000 || diff >= 100_000) return
        if (catchCredit > 0) {
            if (now() - catchCreditAt > 5_000) catchCredit = 0.0
            val used = minOf(catchCredit, diff)
            catchCredit -= used
            diff -= used
        }
        if (diff < 1.0) return
        if (pendingIsland != island) flushPending(true)
        pendingIsland = island
        pendingGain += diff
        pendingAt = now()
    }

    override fun onWorldChange() {
        flushPending(true)
        lastPurse = -1.0
        catchCredit = 0.0
        inventoryCounts = null
        dropGuard.clear()
        castPos = null
        killPos = null
        castAt = 0L
        killAt = 0L
        lastInAreaAt = 0L
        nearSeaCreatures = false
        isFishing = false
    }

    // ---------------- Summary ----------------

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?)
    class Summary(val entries: List<Entry>, val itemsValue: Double, val coins: Long, val mobCoins: Long, val catches: Long, val profit: Double, val perCatch: Double, val seconds: Long, val perHour: Double)

    fun price(data: FishingProfitData, name: String): Double? {
        PriceData.dyeId(name)?.let { return AuctionData.lowestBin(it) }
        val id = data.itemIds[name] ?: PriceData.idForName(name)
        if (!PriceData.onBazaar(id)) AuctionData.lowestBin(id)?.let { return it }
        return PriceData.price(id, config.priceSource)
    }

    fun summary(island: String = currentIsland()): Summary {
        val data = fix(shown(island))
        val entries = data.items.map { (name, item) -> Entry(name, item.amount, item.timesGained, price(data, name)?.let { it * item.amount }) }
            .sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val profit = itemsValue + data.coins + data.mobCoins
        val perHour = if (data.seconds >= 60) profit * 3600.0 / data.seconds else 0.0
        return Summary(entries, itemsValue, data.coins, data.mobCoins, data.catches, profit, if (data.catches > 0) profit / data.catches else 0.0, data.seconds, perHour)
    }

    // ---------------- HUD ----------------

    override fun isEnabled() = tracking && config.showHud

    override fun shownInEditor() = isEnabled() && islandHere() != null

    private fun hudIsland(): String? = if (isEnabled()) activeIsland() else null

    override fun lines(): List<HudLine> {
        if (mc.gui.screen() is net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>) return emptyList()
        return hudIsland()?.let { draw(it) }.orEmpty()
    }

    override fun previewLines() = draw(islandHere() ?: currentIsland())

    override val perfLabel = "fishing profit"

    override fun inventoryDisplay(screen: net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>): dev.ice.render.InventoryHud.Display? {
        val island = hudIsland() ?: return null
        val lines = draw(island)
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

    private fun draw(island: String): List<HudLine> = buildList {
        val sum = summary(island)
        val fmt = PestProfitTracker::shortFormat
        add(HudLine("§e§lFishing Profit §7($island) " + if (config.showSession) "§7Session" else "§7Total"))
        val max = config.maxItemLines.coerceIn(1, 15)
        for ((index, entry) in sum.entries.withIndex()) {
            if (index >= max) break
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            add(HudLine("§7${entry.amount.addSeparators()}x ${PriceData.rarityColor(entry.name)}${entry.name}§7: $value", smallIcon = dev.ice.utils.ItemIcons.hudIcon(entry.name)))
        }
        if (sum.entries.size > max) add(HudLine(" §8+${sum.entries.size - max} more"))
        if (sum.coins > 0) add(HudLine("§6Fished Coins§7: §6${fmt(sum.coins.toDouble())}", smallIcon = dev.ice.utils.ItemIcons.hudCoins))
        if (sum.mobCoins > 0) add(HudLine("§6Mob Kill Coins§7: §6${fmt(sum.mobCoins.toDouble())}", smallIcon = dev.ice.utils.ItemIcons.hudCoins))
        add(HudLine("§7Catches: §e${sum.catches.addSeparators()}"))
        add(HudLine("§eTotal Profit: §6${sum.profit.addSeparators()} coins"))
        add(HudLine("§ePer catch: §6${fmt(sum.perCatch)}"))
        if (sum.seconds >= 60) add(HudLine("§ePer hour: §6${fmt(sum.perHour)} §7(${SeaCreatureFeatures.formatTime(sum.seconds * 1000)})"))
    }
}
