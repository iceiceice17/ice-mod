package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.PestProfitData
import dev.ice.config.PestProfitTrackerConfig
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.utils.addSeparators
import dev.ice.utils.formatDuration
import dev.ice.utils.groupOrNull
import dev.ice.utils.matchMatcher
import dev.ice.utils.now
import dev.ice.render.HudRenderer
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import java.util.regex.Pattern

/**
 * Port of SkyHanni PestProfitTracker (features/garden/tracker/PestProfitTracker.kt), simplified:
 *  - "You received 7x Enchanted Potato for killing a Locust!" -> item + amount + kill
 *    (Field Mouse counts the kill only on Dung, Lunar Moth only on Enchanted Sunflower, Overclocker never)
 *  - "RARE DROP! / PET DROP! <item> x9 (+134<overbloom>)" / "(Cocoaleech)" -> item, no extra kill
 *  - "SPRAYONATOR! You sprayed Plot - X with 3 Plant Matter!" -> spray cost is subtracted
 *  - purse +1,000..10,000 right after a pest kill -> "Pest Kill Coins"
 * Prices: Bazaar / NPC from the public Hypixel API (PriceData). Pets / auction items show "?".
 */
object PestProfitTracker : HudFeature {
    private val config: PestProfitTrackerConfig get() = Config.profitTrackers.pests
    /** Turned on, and not on the Hypixel Alpha network (test server: nothing is tracked there). */
    private val tracking get() = config.enabled && !dev.ice.data.SkyBlockData.isAlpha

    override val label = "Pest Profit Tracker"
    override val position get() = config.position
    override val defaultPosition get() = PestProfitTrackerConfig.DEFAULT_POSITION

    private val pestDeathPattern =
        Pattern.compile("^You received (?<amount>[\\d,]+)x (?<item>.+) for killing an? (?<pest>.+)!$")
    private val rareDropPattern = Pattern.compile(
        "^(?:RARE|PET) DROP! (?<item>.+?)(?: x(?<amount>[\\d,]+))? \\((?:\\+[\\d.,]+\\S*|Cocoaleech)\\)$",
    )
    private val sprayPattern =
        Pattern.compile("^SPRAYONATOR! You sprayed Plot - .+ with (?:(?<amount>\\d+) )?(?<spray>.+)!$")
    /** "CHARM! You charmed the Fly and received 3 Fly Shards!" (SkyHanni ShardGainEvent, source CHARM) */
    private val charmShardPattern =
        Pattern.compile("^CHARM! You charmed (?:the |an? )?(?<mob>.+?) and received (?<amount>\\d+) (?<shard>.+?) Shards?!$")

    /** Harvest Feast drops that can come from pests (SkyHanni RareCropDropType with a pestType). */
    private val rareCropPattern = Pattern.compile("^(?:VERY )?RARE CROP! (?<item>.+?)(?: \\(.*)?$")
    private val pestRareCrops = setOf(
        "Cornucopia", "Carrot Zest", "Deepfries", "Aggourdian", "Cane Knot", "Melon Juice", "Cactus Flower",
        "Designer Coffee Beans", "Feastfungus", "Botroot", "Salted Sunflower Seeds", "Crystalized Moonlight", "Floral Gelatin",
    )

    /** Pest shard names (the shard name is the pest name, except Slug -> Keeled Slug). */
    private val pestShards = setOf(
        "Fly", "Locust", "Field Mouse", "Cricket", "Earthworm", "Beetle", "Rat", "Keeled Slug", "Moth",
        "Mosquito", "Firefly", "Dragonfly", "Mite", "Praying Mantis", "Lunar Moth",
    )

    private val pursePattern = Pattern.compile("\\s*(?:Purse|Piggy): (?<coins>[\\d,]+(?:\\.\\d+)?).*")

    /** "§6§lPET DROP! §r§6Slug §e(§e+78)": rarity from the color of the pet name. */
    private val petDropRawPattern = Pattern.compile("^(?:§r)?§6§lPET DROP! (?:§r)?(?:§[k-or])*§(?<color>[0-9a-f])(?:§.)*(?<pet>[^§(]+?) (?:§.)*\\(.*")
    private var pendingPetRarity: Pair<String, String>? = null

    private fun rarityName(color: String) = when (color) {
        "f" -> "Common"
        "a" -> "Uncommon"
        "9" -> "Rare"
        "5" -> "Epic"
        "6" -> "Legendary"
        "d" -> "Mythic"
        else -> null
    }

    /** Called with the message WITH color codes, before onChat. */
    fun onRawChat(message: String) {
        pendingPetRarity = null
        petDropRawPattern.matchMatcher(message) {
            val rarity = rarityName(group("color")) ?: return
            pendingPetRarity = group("pet").trim() to rarity
        }
    }

    private var session = PestProfitData()
    private var lastKill = 0L
    private var lastPurse = -1.0
    private var lastSecond = 0L

    private fun total(): PestProfitData =
        Config.garden.pestProfit.getOrPut(PestTracker.profileId) { PestProfitData() }

    private fun shown(): PestProfitData = if (config.showSession) session else total()

    override fun isEnabled() = SkyBlockData.inOwnGarden && tracking

    override fun shownInEditor() = config.enabled && SkyBlockData.inOwnGarden

    override fun previewLines() = listOf(
        HudLine("§e§lPest Profit Tracker"),
        HudLine(" §716x §fEnchanted Sugar Cane§7: §6512.3k"),
        HudLine(" §72x §fMutant Nether Wart§7: §6180.4k"),
        HudLine(" §6Pest Kill Coins§7: §645.1k"),
        HudLine("§7Pests killed: §e24"),
        HudLine("§aSprays used: §a3 §7(§c-12.4k§7)"),
        HudLine("§eTotal Profit: §6725,420 coins"),
        HudLine("§ePer kill: §630.2k §7| §eper hour: §61.2M"),
    )

    // ---------------- Tracking ----------------

    override fun onChat(message: String) {
        if (!SkyBlockData.inOwnGarden || !tracking) return

        pestDeathPattern.matchMatcher(message) {
            val item = group("item").trim()
            val pest = group("pest").trim()
            val amount = group("amount").replace(",", "").toLongOrNull() ?: return
            addItem(item, amount)
            val countKill = when {
                pest.equals("Field Mouse", true) -> item.equals("Dung", true)
                pest.equals("Lunar Moth", true) -> item.equals("Enchanted Sunflower", true)
                else -> !item.contains("Overclocker", true)
            }
            if (countKill) addKill(pest)
            return
        }

        rareDropPattern.matchMatcher(message) {
            // Only pest drops: right after a pest kill
            if (now() - lastKill > 5000) return
            var item = group("item").trim()
            // Pets: "Slug" -> "Slug (Epic)" so they get their own price
            pendingPetRarity?.let { (pet, rarity) -> if (pet == item) item = "$item ($rarity)" }
            val amount = groupOrNull("amount")?.replace(",", "")?.toLongOrNull() ?: 1L
            addItem(item, amount)
            return
        }

        charmShardPattern.matchMatcher(message) {
            val shard = group("shard").trim()
            if (shard !in pestShards) return
            addItem("$shard Shard", group("amount").toLong())
            return
        }

        rareCropPattern.matchMatcher(message) {
            val item = group("item").trim()
            // Only when it came from a pest (SkyHanni: vacuum or lasso in hand)
            if (item in pestRareCrops && (Garden.hasVacuumInHand() || Garden.hasLassoInHand() || now() - lastKill < 5000)) {
                addItem(item, 1)
            }
            return
        }

        sprayPattern.matchMatcher(message) {
            val spray = group("spray").trim()
            val amount = groupOrNull("amount")?.toLongOrNull() ?: 1L
            for (data in listOf(session, total())) data.sprays.merge(spray, amount, Long::plus)
            Config.save()
        }
    }

    private fun addItem(name: String, amount: Long) {
        for (data in listOf(session, total())) {
            // Imported (SkyHanni) entries are stored by item id: keep adding to them
            val id = PriceData.idForName(name)
            val key = if (data.items.containsKey(id)) id else name
            val item = dev.ice.data.ProfitIgnore.track(data.items, key)
            item.amount += amount
            item.timesGained++
        }
        Config.save()
    }

    private fun addKill(pest: String) {
        lastKill = now()
        if (pendingCoins > 0 && now() - pendingCoinsTime < 5_000) addCoins(pendingCoins)
        pendingCoins = 0.0
        for (data in listOf(session, total())) data.kills.merge(pest, 1L, Long::plus)
    }

    /** Purse gain that came before the kill message (the scoreboard and chat arrive in any order). */
    private var pendingCoins = 0.0
    private var pendingCoinsTime = 0L

    /** Drops without a chat message (SkyHanni noMessageDrops): found by counting books in the inventory. */
    private val silentDrops = listOf(
        Regex("pesterminator:1\\b") to "Pesterminator I",
        Regex("ultimate_sunset:1\\b") to "Ultimate Sunset I",
    )
    private var lastBookCounts: IntArray? = null

    private fun checkSilentDrops() {
        // Only in the Garden (reads the NBT of every inventory item)
        if (!SkyBlockData.inOwnGarden) {
            lastBookCounts = null
            return
        }
        val player = mc.player ?: return
        val inv = player.inventory
        val counts = IntArray(silentDrops.size)
        for (i in 0 until inv.containerSize) {
            val stack = inv.getItem(i)
            if (stack.isEmpty || SkyBlockData.skyBlockId(stack) != "ENCHANTED_BOOK") continue
            val tag = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: continue
            silentDrops.forEachIndexed { index, (regex, _) -> if (regex.containsMatchIn(tag)) counts[index] += stack.count }
        }
        val last = lastBookCounts
        lastBookCounts = counts
        if (last == null || mc.gui.screen() != null || !SkyBlockData.inOwnGarden) return
        // Picked up while killing pests (SkyHanni: vacuum or lasso in hand)
        if (!(Garden.hasVacuumInHand() || Garden.hasLassoInHand() || now() - lastKill < 10_000)) return
        silentDrops.forEachIndexed { index, (_, name) ->
            val gained = counts[index] - last[index]
            if (gained > 0 && !dev.ice.utils.ItemGainGuard.inventoryGainIgnored(name)) addItem(name, gained.toLong())
        }
    }

    override fun onDataUpdate() {
        if (!tracking) return
        runCatching { checkSilentDrops() }
        // Pest kill coins (SkyHanni PestProfitTracker.onPurseChange): purse grows by 1k..10k
        // while you are killing pests (a pest kill in the last 15 s, like SkyHanni's lastPestKillTimes)
        val purse = SkyBlockData.scoreboardLines.firstNotNullOfOrNull { line ->
            pursePattern.matchMatcher(line) { group("coins").replace(",", "").toDoubleOrNull() }
        } ?: return
        val diff = purse - lastPurse
        if (lastPurse >= 0 && SkyBlockData.inOwnGarden && diff in 1000.0..10000.0 && mc.gui.screen() == null) {
            if (now() - lastKill < 15_000) {
                addCoins(diff)
            } else {
                pendingCoins = diff
                pendingCoinsTime = now()
            }
        }
        lastPurse = purse
    }

    private fun addCoins(coins: Double) {
        for (data in listOf(session, total())) data.coins += Math.round(coins)
        Config.save()
    }

    override fun onTick(ticks: Int) {
        if (!tracking) return
        val second = now() / 1000
        if (second == lastSecond) return
        lastSecond = second
        PriceData.tick()
        // Uptime: seconds in the Garden while farming or killing pests (SessionUptime.Garden)
        if (SkyBlockData.inOwnGarden && (now() - CropBreakMute.lastCropBreak < 30_000 || now() - lastKill < 30_000)) {
            session.uptimeSeconds++
            total().uptimeSeconds++
            if (second % 30 == 0L) Config.save()
        }
    }

    override fun onWorldChange() {
        lastPurse = -1.0
        lastBookCounts = null
    }

    /** Total reset also clears the session. */
    private fun resetTotal() {
        Config.garden.pestProfit[PestTracker.profileId] = PestProfitData()
        session = PestProfitData()
        Config.save()
    }

    private fun resetSession() {
        session = PestProfitData()
    }

    // ---------------- /profit pests ----------------

    fun setSession(session: Boolean) {
        inventoryLines = null
        config.showSession = session
        Config.save()
    }

    /** Resets what is shown now (session or total), without a chat message. */
    fun resetShown() {
        if (config.showSession) resetSession() else resetTotal()
    }

    /** Resets what is shown now (session or total). */
    // ---------------- Display ----------------

    private fun shouldShow(): Boolean {
        if (!isEnabled()) return false
        if (config.hideWhileFarming && now() - CropBreakMute.lastCropBreak < 2000) return false
        if (!config.onlyWhenRelevant) return true
        val held = SkyBlockData.heldItemId.orEmpty()
        return Garden.hasVacuumInHand() || held.contains("SPRAYONATOR") || now() - lastKill < config.timeDisplayed.coerceIn(1, 30) * 1000L
    }

    override fun lines(): List<HudLine> {
        // With an inventory open it is drawn on top of the screen instead (with the Session/Total switch)
        if (mc.gui.screen() is AbstractContainerScreen<*>) return emptyList()
        if (!shouldShow()) return emptyList()
        return drawDisplay(shown())
    }

    // ---------------- In inventories: Session / Total switch ----------------

    private val hookedScreens = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())
    private var sessionHit: IntArray? = null
    private var totalHit: IntArray? = null

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hookedScreens.add(screen)) return@register
            ScreenEvents.afterExtract(screen).register { _, graphics, _, _, _ -> dev.ice.utils.Perf.measure("menu: pest profit") { drawInInventory(graphics) } }
            ScreenMouseEvents.allowMouseClick(screen).register { _, event -> !clickInInventory(event.x(), event.y()) }
        }
    }

    private fun switchLine(): String {
        val session = if (config.showSession) "§b§l[Session]" else "§7Session"
        val total = if (!config.showSession) "§b§l[Total]" else "§7Total"
        return "§7Show: $session §8| $total"
    }

    private var inventoryLines: List<HudLine>? = null
    private var inventorySize: Pair<Int, Int> = 0 to 0
    private var inventoryLinesTime = 0L

    private fun drawInInventory(g: GuiGraphicsExtractor) {
        sessionHit = null
        totalHit = null
        if (!isEnabled() || mc.gui.hud.isHidden) return
        // Rebuilt 10 times a second, not every frame
        val cached = inventoryLines
        val lines = if (cached != null && now() - inventoryLinesTime < 100) cached else {
            (drawDisplay(shown()) + HudLine(switchLine())).also {
                inventoryLines = it
                inventorySize = HudRenderer.size(it)
                inventoryLinesTime = now()
            }
        }
        HudRenderer.renderLines(g, config.position, lines, inventorySize)

        // Click areas of "Session" and "Total" in the last line (screen coordinates)
        val font = mc.font
        val scale = config.position.scale
        val (ox, oy) = HudRenderer.clampedOrigin(config.position, lines, inventorySize)
        val lineY = oy + (lines.dropLast(1).sumOf { HudRenderer.lineHeight(it) } * scale).toInt()
        val lineH = (10 * scale).toInt()
        val prefix = "§7Show: "
        val session = if (config.showSession) "§b§l[Session]" else "§7Session"
        val sx1 = ox + (font.width(prefix) * scale).toInt()
        val sx2 = sx1 + (font.width(session) * scale).toInt()
        val tx1 = ox + (font.width("$prefix$session §8| ") * scale).toInt()
        val tx2 = ox + (font.width(switchLine()) * scale).toInt()
        sessionHit = intArrayOf(sx1, lineY, sx2, lineY + lineH)
        totalHit = intArrayOf(tx1, lineY, tx2, lineY + lineH)
    }

    /** true = the click was on the switch (and is consumed). */
    private fun clickInInventory(x: Double, y: Double): Boolean {
        fun IntArray.has() = x >= this[0] && x < this[2] && y >= this[1] && y < this[3]
        when {
            sessionHit?.has() == true -> setSession(true)
            totalHit?.has() == true -> setSession(false)
            else -> return false
        }
        return true
    }

    private val maxLines get() = Config.profitTrackers.pests.maxItemLines.coerceIn(1, 15)

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?, val color: String)
    class SprayEntry(val name: String, val count: Long, val cost: Double?)
    class Summary(
        val entries: List<Entry>,
        val coins: Long,
        val kills: Map<String, Long>,
        val totalKills: Long,
        val sprays: List<SprayEntry>,
        val sprayCost: Double,
        val dropsValue: Double,
        val profit: Double,
        val perKill: Double,
        val perHour: Double,
        val uptimeSeconds: Long,
    )

    val showingSession get() = config.showSession

    /** Everything the HUD and the /profit menu show, with prices applied. */
    fun summary(data: PestProfitData = shown()): Summary {
        val source = config.priceSource
        val entries = data.items.filterKeys { !dev.ice.data.ProfitIgnore.ignored(it) }.map { (name, item) ->
            val value = (petPrice(name) ?: PriceData.trackerPrice(name, source))?.let { it * item.amount }
            val display = PriceData.displayName(name)
            Entry(display, item.amount, item.timesGained, value, itemColor(name))
        }.sortedByDescending { it.value ?: -1.0 }
        val dropsValue = entries.sumOf { it.value ?: 0.0 }
        val sprays = data.sprays.map { (spray, count) ->
            SprayEntry(spray, count, PriceData.price(PriceData.idForName(spray), source)?.let { it * count })
        }.sortedByDescending { it.count }
        val sprayCost = sprays.sumOf { it.cost ?: 0.0 }
        val profit = dropsValue + data.coins - sprayCost
        val totalKills = data.kills.values.sum()
        return Summary(
            entries, data.coins, data.kills.toList().sortedByDescending { it.second }.toMap(), totalKills,
            sprays, sprayCost, dropsValue, profit,
            if (totalKills > 0) profit / totalKills else 0.0,
            if (data.uptimeSeconds > 0) profit * 3600 / data.uptimeSeconds else 0.0,
            data.uptimeSeconds,
        )
    }

    private fun drawDisplay(data: PestProfitData): List<HudLine> = buildList {
        val sum = summary(data)
        add(HudLine("§e§lPest Profit Tracker " + if (config.showSession) "§7(Session)" else "§7(Total)"))

        for ((index, entry) in sum.entries.withIndex()) {
            if (index >= maxLines) break
            val valueText = entry.value?.let { "§6${shortFormat(it)}" } ?: "§8?"
            add(HudLine("§7${entry.amount.addSeparators()}x ${entry.color}${entry.name}§7: $valueText", smallIcon = dev.ice.utils.ItemIcons.hudIcon(entry.name)))
        }
        if (sum.entries.size > maxLines) add(HudLine(" §8+${sum.entries.size - maxLines} more"))
        if (sum.coins > 0) add(HudLine("§6Pest Kill Coins§7: §6${shortFormat(sum.coins.toDouble())}", smallIcon = dev.ice.utils.ItemIcons.hudCoins))

        add(HudLine("§7Pests killed: §e${sum.totalKills.addSeparators()}"))
        val spraysUsed = sum.sprays.sumOf { it.count }
        if (spraysUsed > 0) add(HudLine("§aSprays used: §a$spraysUsed §7(§c-${shortFormat(sum.sprayCost)}§7)"))

        val color = if (sum.profit >= 0) "§6" else "§c"
        add(HudLine("§eTotal Profit: $color${sum.profit.addSeparators()} coins"))
        add(HudLine("§ePer kill: §6${shortFormat(sum.perKill)} §7| §ePer hour: §6${shortFormat(sum.perHour)}"))
        if (sum.uptimeSeconds > 0) add(HudLine("§7Time: §b${formatDuration(sum.uptimeSeconds * 1000)}"))
        if (!PriceData.hasPrices) {
            add(HudLine(PriceData.lastError?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices..."))
        }
    }

    /** Pet drops have no Bazaar / API price (pets are not in the items API): fixed NPC prices. A plain "Slug" (counted before 1.6.3) counts as Epic. */
    private val petPrices = mapOf(
        // Slugs drop only as Common now (250k); Epic / Legendary ones already counted keep their price
        "Slug (Common)" to 250_000.0,
        "Slug (Epic)" to 500_000.0,
        "Slug (Legendary)" to 5_000_000.0,
        "Rat (Legendary)" to 5_000.0,
    )

    private fun petPrice(name: String): Double? = petPrices[name] ?: petPrices["$name (Epic)"]

    /** Rarity color (old plain "Slug" entries count as Epic). */
    fun itemColor(name: String): String =
        if (petPrices.containsKey("$name (Epic)")) "§5" else PriceData.rarityColor(name)

    private val trailingZeros = Regex("([.,]\\d*?)0+(?=[kMB]$)")
    private val trailingPoint = Regex("[.,](?=[kMB]$)")

    /** 500000 -> "500k", 2330000 -> "2.33M", 2300000 -> "2.3M" (no trailing zeros). */
    fun shortFormat(value: Double): String {
        val abs = Math.abs(value)
        val sign = if (value < 0) "-" else ""
        val text = when {
            abs >= 1_000_000_000 -> "%.2f".format(abs / 1_000_000_000) + "B"
            abs >= 1_000_000 -> "%.2f".format(abs / 1_000_000) + "M"
            abs >= 1_000 -> "%.1f".format(abs / 1_000) + "k"
            else -> "%.0f".format(abs)
        }
        // "500.0k" -> "500k", "2.30M" -> "2.3M" (decimal point or comma, depending on the system language)
        return sign + text.replace(trailingZeros, "$1").replace(trailingPoint, "")
    }
}
