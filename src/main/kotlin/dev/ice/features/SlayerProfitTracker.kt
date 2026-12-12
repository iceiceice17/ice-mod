package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.SlayerProfitData
import dev.ice.config.SlayerProfitTrackerConfig
import dev.ice.data.AuctionData
import dev.ice.data.PestTracker
import dev.ice.data.PriceData
import dev.ice.data.SkyBlockData
import dev.ice.utils.addSeparators
import dev.ice.utils.now
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent

/**
 * Port of SkyHanni SlayerProfitTracker, one tracker per slayer type (all tiers together), shown in a HUD
 * during a slayer quest and in /profit -> Slayers.
 *
 *  - Rare drops from chat (RARE / VERY RARE / CRAZY RARE ... DROP!), e.g. books like "Smite VI", only items on the list;
 *  - Drops: slayer items that land in your inventory (inventory difference, like SkyHanni ItemAddManager)
 *    or in your sacks ("[Sacks] +N items" hover text), only while a slayer quest is active;
 *    like SkyHanni only known slayer drops count (SkyHanni takes the list from its repo, ICE has it built in:
 *    [drops] for boss / miniboss loot, [mobDrops] for the mobs you kill to spawn the boss).
 *  - Mob Kill Coins: purse gains below 100k during the quest (SkyHanni PurseChangeCause.GAIN_MOB_KILL).
 *  - Spawn costs: purse loss up to 350k right after "SLAYER QUEST STARTED!", and
 *    "Took 1.9k coins from your bank for auto-slayer..." (SkyHanni autoSlayerBankPattern).
 *  - Bosses killed: "SLAYER QUEST COMPLETE!" (SkyHanni SlayerApi) or "NICE! SLAYER BOSS SLAIN!", once per boss.
 * Items not on the Bazaar are priced by lowest BIN.
 */
object SlayerProfitTracker : HudFeature, dev.ice.render.InventoryHud.Overlay {
    private val petLevel = Regex("^\\[Lvl \\d+] ")
    private val config: SlayerProfitTrackerConfig get() = Config.profitTrackers.slayers
    /** Turned on, and not on the Hypixel Alpha network (test server: nothing is tracked there). */
    private val tracking get() = config.enabled && !dev.ice.data.SkyBlockData.isAlpha

    override val label = "Slayer Profit Tracker"
    override val position get() = config.position
    override val defaultPosition get() = SlayerProfitTrackerConfig.DEFAULT_POSITION

    val types = listOf("Revenant", "Tarantula", "Sven", "Voidgloom", "Inferno", "Vampire")

    /** Scoreboard boss name -> slayer type. */
    private fun typeOf(bossLine: String): String? = when {
        bossLine.contains("Revenant") || bossLine.contains("Atoned Horror") -> "Revenant"
        bossLine.contains("Tarantula") -> "Tarantula"
        bossLine.contains("Sven") -> "Sven"
        bossLine.contains("Voidgloom") -> "Voidgloom"
        bossLine.contains("Inferno") -> "Inferno"
        bossLine.contains("Riftstalker") || bossLine.contains("Bloodfiend") -> "Vampire"
        else -> null
    }

    /** Slayer drops (boss and miniboss loot) by display name. */
    val drops: Map<String, Set<String>> = mapOf(
        // Hypixel SkyBlock Wiki slayer drop navigation + the user's additions; Paragon Shard for every slayer
        "Revenant" to setOf(
            "Revenant Flesh", "Revenant Viscera", "Foul Flesh", "Pestilence Rune", "Undead Catalyst", "Revenant Shard",
            "Beheaded Horror", "Revenant Catalyst", "Snake Rune", "Scythe Blade", "Severed Hand", "Shredded Sinew",
            "Shard of the Shredded", "Warden Heart", "Smite VI", "Matcha Dye", "Golden Powder", "Ghoul (Epic)",
            "Ghoul (Legendary)", "Paragon Shard",
            // Slayer Fragment (T4/T5 minibosses with the Packmaster Shard's attribute, 0.28)
            "Revenant Fragment",
        ),
        "Tarantula" to setOf(
            "Tarantula Web", "Toxic Arrow Poison", "Bite Rune", "Darkness Within Rune", "Spider Catalyst", "Fly Swatter",
            "Tarantula Catalyst", "Tarantula Talisman", "Vial of Venom", "Digested Mosquito", "Shriveled Wasp",
            "Ensnared Snail", "Primordial Eye", "Bane of Arthropods VI", "Primordial Shard", "Brick Red Dye", "Paragon Shard",
            "Tarantula Fragment",
        ),
        "Sven" to setOf(
            // Grizzly Bait is called "Grizzly Salmon" in the drop message
            "Wolf Tooth", "Hamster Wheel", "Spirit Rune", "Critical VI", "Grizzly Bait", "Grizzly Salmon", "Red Claw Egg",
            "Overflux Capacitor", "Couture Rune", "Furball", "Celeste Dye", "Paragon Shard",
            // Tier V (Packmaster Soul, 0.27.4): Butcher VI book, enchant upgrades for Butcher VII / Critical VII,
            // Plasma Nucleus (moved from the Darker Auction), the attribute shard, the Poochtergeist miniboss' catalyst
            "Butcher VI", "Nature Spirit", "Pointy Eye", "Plasma Nucleus", "Ever Regenerating Heart", "Packmaster Shard",
            "Strong Wolf Catalyst", "Slayen't Ring", "Bowl of Fresh Air", "Golden Tooth", "Gold Tooth",
            "Sven Fragment", "Soul of the Omega",
        ),
        "Voidgloom" to setOf(
            "Null Sphere", "Twilight Arrow Poison", "Null Atom", "Endersnake Rune", "Mana Steal I", "Summoning Eye",
            "Transmission Tuner", "Hazmat Enderman", "Pocket Espresso Machine", "Smarty Pants I", "Ender Slayer VII",
            "End Rune", "Enchant Rune", "Handy Blood Chalice", "Sinful Dice", "Exceedingly Rare Ender Artifact Upgrade",
            "Etherwarp Merger", "Judgement Core", "End Stone Idol", "Void Conqueror Enderman Skin", "Raw Soulflow",
            "Null Ovoid", "Byzantium Dye", "Paragon Shard",
            // New drop (0.25% from T3/T4)
            "Big Brain III",
            "Voidgloom Fragment",
        ),
        "Inferno" to setOf(
            // Wisp's potion drops as "Wisp's Ice-Flavored Water I Splash Potion"
            "Derelict Ashe", "Enchanted Blaze Powder", "Lavatears Rune", "Wisp's Ice-Flavored Water",
            "Wisp's Ice-Flavored Water I Splash Potion", "Bundle of Magma Arrows", "Inferno Demonlord Shard", "Smoldering",
            "Mana Disintegrator", "Scorched Books", "Kelvin Inverter", "Blaze Rod Distillate", "Glowstone Distillate",
            "Magma Cream Distillate", "Nether Wart Distillate", "Gabagool Distillate", "Archfiend Dice",
            "High Class Archfiend Dice", "Fiery Burst Rune", "Fine Opal Gemstone",
            "Wilson's Engineering Plans", "Subzero Inverter", "Duplex I", "Scorched Power Crystal", "Flame Dye", "Paragon Shard",
            // New drop (0.05% from T4)
            "Sharpness VII",
            "Inferno Fragment",
        ),
        "Vampire" to setOf(
            "Covenant Seal", "Bubba Blister", "Chocolate Chip", "Guardian Lucky Block", "McGrubber's Burger",
            "Unfanged Vampire Part", "Fang-tastic Chocolate Chip", "Vampire Dentist Relic", "Enchanted Book Bundle",
            "Coven Seal", "Sangria Dye", "Paragon Shard",
        ),
    )

    /**
     * Where each slayer counts, like SkyHanni SlayerApi.checkTypeForCurrentArea (with its default settings):
     * whole islands here, the rest by the scoreboard location in [subAreas].
     */
    private val islands = mapOf(
        "Revenant" to emptySet(),
        "Tarantula" to emptySet(),
        "Sven" to emptySet(),
        // The whole End except the Dragon's Nest (SkyHanni: voidgloomInNoArea on, voidgloomInNest off)
        "Voidgloom" to setOf("The End"),
        "Inferno" to emptySet(),
        "Vampire" to emptySet(),
    )

    private val dragonsNest = Regex("^[^A-Za-z0-9]*\\s*Dragon's Nest\\s*$", RegexOption.IGNORE_CASE)

    /** You are where the boss of [type] can be killed. */
    private fun inCorrectArea(type: String): Boolean {
        // Island unknown (tab list not loaded yet after a world change): nothing counts or shows, except by the
        // scoreboard location below - otherwise the HUD popped up between islands (dungeons...)
        val island = SkyBlockData.currentIsland?.let(::islandKey)
        if (island != null && islands[type].orEmpty().any { islandKey(it) == island }) {
            if (type == "Voidgloom" && SkyBlockData.scoreboardLines.any { dragonsNest.matches(it.trim()) }) return false
            return true
        }
        // Other areas by the scoreboard location ("⏣ Howling Cave"), only on their islands
        val areas = subAreas[type] ?: return false
        if (island != null && island !in subAreaIslands) return false
        // The icon in front of the location isn't always "⏣" (26.3 shows another glyph): a line that is only
        // icon + name ("Crypts: 5" in a dungeon is not a location)
        return SkyBlockData.scoreboardLines.any { line -> areas.any { it.matches(line.trim()) } }
    }

    /** Islands of the [subAreas], as [islandKey]. */
    private val subAreaIslands by lazy { setOf("Hub", "The Park", "Moonglade Marsh", "Crimson Isle", "Spider's Den", "The Rift").map(::islandKey).toSet() }

    /**
     * Scoreboard locations where the boss is farmed (SkyHanni's list). Our own choices on top: Sven also in the
     * Restless Cave (Moonglade Marsh); Inferno only in the Smoldering Tomb (SkyHanni also Stronghold / The Wasteland).
     */
    private val subAreas: Map<String, List<Regex>> = mapOf(
        "Revenant" to listOf("Revenant Cave", "Crypts?", "Graveyard"),
        "Tarantula" to listOf("Spider Mound", "Arachne's Burrow", "Arachne's Sanctuary", "Burning Desert"),
        "Sven" to listOf("Ruins", "Howling Cave", "Spirit Cave", "Soul Cave", "Restless Cave"),
        "Inferno" to listOf("Smoldering Tomb"),
        "Vampire" to listOf("Stillgore Ch.teau", "Oubliette"),
    ).mapValues { (_, names) -> names.map { Regex("^[^A-Za-z0-9]*\\s*$it\\s*$", RegexOption.IGNORE_CASE) } }

    /** "The Park" / "Park" / "the park " -> "park": the tab list doesn't always write the island the same way. */
    private fun islandKey(name: String): String =
        name.lowercase().filter { it.isLetterOrDigit() || it == ' ' || it == '\'' }.trim().removePrefix("the ").replace(" ", "")

    /**
     * Rare drops and shards of the mobs you kill to spawn the boss (common drops don't count).
     * Filled per slayer from the user's list; mob kill coins are counted separately.
     */
    val mobDrops: Map<String, Set<String>> = mapOf(
        "Revenant" to emptySet(),
        "Tarantula" to emptySet(),
        "Sven" to emptySet(),
        "Voidgloom" to emptySet(),
        "Inferno" to emptySet(),
        "Vampire" to emptySet(),
    )

    /** Everything that counts for [type]: boss / miniboss loot and mob drops. */
    private fun allowed(type: String): Set<String> = drops[type].orEmpty() + mobDrops[type].orEmpty()

    private val leadingSymbols = Regex("^[^A-Za-z0-9]+")
    private val romanSuffix = Regex(" [IVX]+$")

    /**
     * The name to count [raw] under, or null if it isn't on the list of [type].
     * Symbols in front are removed ("◆ Bite Rune I"); runes are listed without their level, so
     * "Bite Rune I" counts for "Bite Rune" (and is kept with its level for the price).
     */
    private fun countedName(type: String, raw: String): String? {
        val name = raw.replace(leadingSymbols, "").trim()
        // Mob drops only while you are spawning the boss (killing mobs for the quest)
        val allowed = if (phase == Phase.SPAWNING) allowed(type) else drops[type].orEmpty()
        if (name in allowed) return name
        if (name.replace(romanSuffix, "") in allowed) return name
        return null
    }

    // ---------------- Quest phase / boss count ----------------

    /** Scoreboard "Slayer Quest" part: spawning (kills / XP progress), boss out ("Slay the boss!"), boss slain. */
    enum class Phase { NONE, SPAWNING, BOSS, SLAIN }

    var phase = Phase.NONE
        private set
    private var previousPhase = Phase.NONE

    /** The boss of the current quest was already counted (chat and scoreboard both report it). */
    private var bossCounted = false

    /** "SLAYER QUEST STARTED!" came after the last counted boss: the next spawning phase is a new boss. */
    private var newQuestStarted = false

    /** The boss was cocooned: the cocoon still shows "Slay the boss!", it isn't a new boss until the next quest. */
    private var cocooned = false

    /** Time of the last "SLAYER QUEST STARTED!" (not reset by the spawn cost). */
    private var lastQuestStarted = 0L

    /**
     * [fromChat]: a kill message (cocoon, "SLAYER QUEST COMPLETE!", "SLAYER BOSS SLAIN!"). Fast spawns can go by
     * between two scoreboard reads (it keeps saying "Slay the boss!"), so a kill message after a new
     * "SLAYER QUEST STARTED!" is always the next boss; the stale scoreboard ("Boss slain!") isn't.
     */
    private fun countBoss(fromChat: Boolean = false) {
        // The chat messages and the scoreboard all report the same kill: counted once per boss.
        // Anything within 1 s is the same kill reported twice
        if (now() - lastBossCounted < 1_000) return
        val nextBoss = fromChat && newQuestStarted && lastQuestStarted > lastBossCounted && now() - lastQuestStarted > 1_000
        if (bossCounted && !nextBoss) return
        newQuestStarted = false
        val type = activeType ?: lastType ?: return
        bossCounted = true
        lastBossCounted = now()
        modify(type) { it.bosses++ }
    }

    /** Quest type for drops: the active quest, or the last one right after its boss died (the quest line can vanish first). */
    private fun dropType(): String? = activeType ?: lastType?.takeIf { now() - lastBossCounted < 15_000 }

    private val pursePattern = Regex("^\\s*(?:Purse|Piggy): (?<coins>[\\d,]+(?:\\.\\d+)?)")
    /** The Rift (Vampire) has Motes instead of coins: spawn cost and mob kills are counted in Motes there. */
    private val motesPattern = Regex("^\\s*Motes: (?<coins>[\\d,]+(?:\\.\\d+)?)")

    /** Vampire spawn costs / mob kill gains are Motes, not coins (not part of the coin profit). */
    fun usesMotes(type: String) = type == "Vampire"
    private val autoSlayerBank = Regex("^Took (?<coins>[\\d.,]+[kKmM]?) coins from your bank for auto-slayer\\.\\.\\.$")
    /**
     * "VERY RARE DROP! (Revenant Viscera) (+184✯ Magic Find)", "VERY RARE DROP! (3x Foul Flesh) (...)",
     * "RARE DROP! Enchanted Rotten Flesh (+175✯ Magic Find)". Only items on the slayer's list count.
     */
    private val rareDrop = Regex(
        "^(?:RARE|VERY RARE|CRAZY RARE|INSANE|PRAY TO RNGESUS|RNGESUS INCARNATE) DROP!\\s+\\(?(?:([\\d,]+)x )?(.+?)\\)?(?:\\s+\\((?:\\+[\\d,.]+\\S? Magic Find|[\\d.,]+% Chance)\\))*\\s*$",
    )

    /**
     * One drop is seen twice: as a chat message and as the item in the inventory / sacks, in either order.
     * Each side remembers what it counted for 15 s; the other side only counts what is left over.
     */
    private val fromChat = HashMap<String, Pair<Long, Long>>()
    private val fromPickup = HashMap<String, Pair<Long, Long>>()

    /** Takes up to [amount] of [name] from [counted] (within 15 s); returns what is left to count. */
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

    /** A drop from chat: counted unless the item already came in (inventory / sacks). */
    private fun addFromChat(type: String, name: String, amount: Long) {
        val left = consume(fromPickup, name, amount)
        if (left > 0) {
            addItem(type, name, left)
            remember(fromChat, name, left)
        }
    }

    /**
     * Slayer Fragments are counted only from their "RARE DROP! Inferno Fragment (1% Chance)" message:
     * taking one out of the sack and dropping / picking it up again must not count it again.
     */
    private fun chatOnly(name: String) = name.endsWith(" Fragment")

    /** An item that came in (inventory / sacks): counted unless the chat already reported it. */
    private fun addFromPickup(type: String, name: String, amount: Long) {
        if (chatOnly(name)) return
        val left = consume(fromChat, name, amount)
        if (left > 0) {
            addItem(type, name, left)
            remember(fromPickup, name, left)
        }
    }

    private val charmShard = Regex("^CHARM! You charmed (?:the |an? )?(.+?) and received (\\d+) (.+?) Shards?!$")

    /** SkyHanni SackApi sackChangePattern: "+64 Revenant Flesh (Slayer Sack)" (one per line of the hover). */
    private val sackLine = Regex("\\+([\\d,]+) ([^\\n(]+?) \\(([^)\\n]+)\\)")
    private val amountSuffix = Regex(" x\\d+$")

    private val dropGuard = dev.ice.utils.DropGuard()

    private val sessions = HashMap<String, SlayerProfitData>()
    /** Slayer type of the active quest (from the scoreboard), null = no quest. */
    var activeType: String? = null
        private set
    private var lastType: String? = null
    private var lastPurse = -1.0
    private var lastPursePattern: Regex? = null
    private var questStartedAt = 0L
    private var lastBossCounted = 0L
    private var inventoryCounts: Map<String, Int>? = null
    private var lastSecond = 0L

    private fun totals(): MutableMap<String, SlayerProfitData> =
        Config.data.slayerProfit.getOrPut(PestTracker.profileId) { mutableMapOf() }.also { map ->
            // Saved as "Riftstalker" before it was renamed to "Vampire"
            map.remove("Riftstalker")?.let { map.putIfAbsent("Vampire", it) }
        }

    private fun total(type: String): SlayerProfitData = totals().getOrPut(type) { SlayerProfitData() }.also { fix(it) }
    private fun session(type: String): SlayerProfitData = sessions.getOrPut(type) { SlayerProfitData() }

    @Suppress("SENSELESS_COMPARISON")
    private fun fix(data: SlayerProfitData) {
        if (data.items == null) data.items = mutableMapOf()
        dev.ice.data.ProfitIgnore.purge(data.items)
        if (data.itemIds == null) data.itemIds = mutableMapOf()
    }

    fun shown(type: String): SlayerProfitData = if (config.showSession) session(type) else total(type)

    val showingSession get() = config.showSession

    fun setSession(value: Boolean) {
        config.showSession = value
        Config.save()
    }

    /** Resets the shown data of [type]; a total reset also clears the session. */
    fun resetShown(type: String) {
        sessions[type] = SlayerProfitData()
        if (!config.showSession) {
            totals()[type] = SlayerProfitData()
            Config.save()
        }
    }

    /** Type to show: the active quest, else the last one, else the one picked in /profit. */
    fun currentType(): String = activeType ?: lastType ?: config.selectedType

    private fun modify(type: String, block: (SlayerProfitData) -> Unit) {
        block(session(type))
        block(total(type))
        Config.save()
    }

    private fun addItem(type: String, name: String, amount: Long) {
        modify(type) { data ->
            val item = dev.ice.data.ProfitIgnore.track(data.items, name)
            item.amount += amount
            item.timesGained++
            data.itemIds[name] = petIds[name] ?: PriceData.idForName(name)
        }
    }

    // ---------------- Pets ----------------

    private val petTiers = listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC")
    /** Same as the Dungeon tracker: the petInfo JSON sits inside the NBT text, its quotes may be escaped (\"). */
    private val petTypePattern = Regex("\\\\*\"type\\\\*\":\\\\*\"([A-Z_]+)")
    private val petTierPattern = Regex("\\\\*\"tier\\\\*\":\\\\*\"([A-Z_]+)")

    /** Pet name ("Ghoul (Legendary)") -> lowest BIN id ("GHOUL;4"). */
    private val petIds = HashMap<String, String>()

    /** A pet item ("[Lvl 1] Ghoul") -> "Ghoul (Legendary)" from its petInfo (the name doesn't show the rarity). */
    private fun petName(stack: net.minecraft.world.item.ItemStack, displayName: String): String? {
        if (SkyBlockData.skyBlockId(stack) != "PET") return null
        val tag = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)?.copyTag()?.toString() ?: return null
        val type = petTypePattern.find(tag)?.groupValues?.get(1) ?: return null
        val tier = petTierPattern.find(tag)?.groupValues?.get(1) ?: return null
        val index = petTiers.indexOf(tier).takeIf { it >= 0 } ?: return null
        val name = displayName.replace(petLevel, "") + " (" + tier.lowercase().replaceFirstChar(Char::uppercase) + ")"
        petIds[name] = "$type;$index"
        return name
    }

    // ---------------- Events ----------------

    override fun onWorldChange() {
        inventoryCounts = null
        wornCounts = emptyMap()
        dropGuard.clear()
        lastPurse = -1.0
        // The quest of the old world isn't shown until the new scoreboard says so
        activeType = null
        phase = Phase.NONE
        previousPhase = Phase.NONE
    }

    override fun onDataUpdate() {
        if (!tracking) return
        val lines = SkyBlockData.scoreboardLines
        val questIndex = lines.indexOfFirst { it.trim() == "Slayer Quest" }
        activeType = if (questIndex >= 0) lines.getOrNull(questIndex + 1)?.let { typeOf(it) } else null
        activeType?.let { lastType = it; config.selectedType = it }
        val status = if (questIndex >= 0) lines.drop(questIndex + 2).take(2).joinToString(" ") else ""
        phase = when {
            activeType == null -> Phase.NONE
            status.contains("Slay the boss", ignoreCase = true) -> Phase.BOSS
            status.contains("slain", ignoreCase = true) -> Phase.SLAIN
            else -> Phase.SPAWNING
        }
        // A new boss isn't counted yet: "Slay the boss!" appears again, or the scoreboard shows the spawning
        // progress of a quest started after the last kill. "SLAYER QUEST STARTED!" itself doesn't reset it:
        // with auto-slayer it comes while the scoreboard still says "Boss slain!" (and the kill messages can
        // come after it), which counted one boss twice.
        // After "SLAYER QUEST STARTED!" any spawning progress or a new boss is the next boss, however fast;
        // without it (message missed) only a new "Slay the boss!" 3 s after the kill. A cocoon is never a new boss
        if (newQuestStarted && (phase == Phase.SPAWNING || phase == Phase.BOSS && previousPhase != Phase.BOSS)) {
            bossCounted = false
        } else if (now() - lastBossCounted >= 3_000 && phase == Phase.BOSS && previousPhase != Phase.BOSS && !cocooned) {
            bossCounted = false
        }
        previousPhase = phase
        if (phase == Phase.SLAIN) countBoss()

        val type = activeType
        // Motes in the Rift, coins everywhere else (a type change resets the last value)
        val pattern = if (type != null && usesMotes(type)) motesPattern else pursePattern
        val purse = lines.firstNotNullOfOrNull { pattern.find(SkyBlockData.stripColor(it))?.groups?.get("coins")?.value?.replace(",", "")?.toDoubleOrNull() }
        if (pattern !== lastPursePattern) {
            lastPursePattern = pattern
            lastPurse = -1.0
        }
        if (purse == null) return
        val diff = purse - lastPurse
        if (lastPurse >= 0 && type != null && diff != 0.0) {
            when {
                // Spawn cost: purse loss right after the quest started
                diff < 0 && diff >= -350_000 && now() - questStartedAt < 5_000 -> {
                    questStartedAt = 0L
                    modify(type) { it.spawnCost += (-diff).toLong() }
                }
                // Mob kill coins (no menu open, so it isn't selling / trading)
                diff > 0 && diff < 100_000 && mc.gui.screen() == null && inCorrectArea(type) -> modify(type) { it.coins += diff.toLong() }
            }
        }
        lastPurse = purse
    }

    override fun onChat(message: String) {
        if (!tracking) return
        val text = message.trim()
        if (text.contains("SLAYER QUEST STARTED!")) {
            questStartedAt = now()
            lastQuestStarted = now()
            newQuestStarted = true
            cocooned = false
            return
        }
        // "YOU COCOONED YOUR SLAYER BOSS": the boss died (into the cocoon), counted now
        if (text.contains("COCOONED YOUR SLAYER BOSS")) {
            countBoss(fromChat = true)
            cocooned = true
            return
        }
        // SkyHanni SlayerApi: "SLAYER QUEST COMPLETE!"; also "NICE! SLAYER BOSS SLAIN!" and the scoreboard "Boss slain!".
        // "contains": the message can come with more lines. Counted once per quest.
        if (text.contains("SLAYER QUEST COMPLETE!") || text.contains("SLAYER BOSS SLAIN!")) {
            countBoss(fromChat = true)
            return
        }
        // "CHARM! You charmed the Golden Ghoul and received 3 Golden Ghoul Shards!" (shards go to the Hunting Box)
        charmShard.matchEntire(text)?.let { m ->
            val type = dropType() ?: return
            if (!inCorrectArea(type)) return
            val name = countedName(type, m.groupValues[3].trim() + " Shard") ?: return
            addFromChat(type, name, m.groupValues[2].toLongOrNull() ?: 1L)
            return
        }
        rareDrop.matchEntire(text)?.let { m ->
            val type = dropType() ?: return
            if (!inCorrectArea(type)) return
            val name = countedName(type, m.groupValues[2]) ?: return
            val amount = m.groupValues[1].replace(",", "").toLongOrNull() ?: 1L
            addFromChat(type, name, amount)
            return
        }
        autoSlayerBank.matchEntire(text)?.let { m ->
            val type = activeType ?: lastType ?: return
            val coins = parseShort(m.groups["coins"]!!.value) ?: return
            modify(type) { it.spawnCost += coins.toLong() }
        }
    }

    /** "1.9k" -> 1900, "2,500" -> 2500 */
    private fun parseShort(text: String): Double? {
        val clean = text.replace(",", "")
        val multiplier = when (clean.lastOrNull()?.lowercaseChar()) {
            'k' -> 1_000.0
            'm' -> 1_000_000.0
            else -> 1.0
        }
        return clean.trimEnd('k', 'K', 'm', 'M').toDoubleOrNull()?.times(multiplier)
    }

    /** Called with the raw chat component: "[Sacks] +N items" keeps the items in its hover text. */
    fun onChatComponent(message: Component) {
        if (!tracking) return
        if (!message.string.startsWith("[Sacks]")) return
        // The sack message sums up the last seconds, so it can come a while after the boss died
        val type = activeType ?: lastType?.takeIf { now() - lastBossCounted < 45_000 } ?: return
        if (!inCorrectArea(type)) return
        // Like SkyHanni SackApi: the "Added items" hover text, every "+N Item (Sack)" in it
        val parts = runCatching { message.toFlatList() }.getOrNull().orEmpty() + message
        val added = parts.firstNotNullOfOrNull { part ->
            (part.style.hoverEvent as? HoverEvent.ShowText)?.value()?.string
                ?.let { SkyBlockData.stripColor(it) }?.takeIf { it.trimStart().startsWith("Added") }
        } ?: return
        for (m in sackLine.findAll(added)) {
            // Supercrafted into the sacks / moved around in a Sack menu: not a drop
            if (dev.ice.utils.ItemGainGuard.sackGainIgnored(m.groupValues[2].trim())) continue
            val name = countedName(type, m.groupValues[2]) ?: continue
            addFromPickup(type, name, m.groupValues[1].replace(",", "").toLongOrNull() ?: continue)
        }
    }

    private var wornCounts: Map<String, Int> = emptyMap()

    override fun onTick(ticks: Int) {
        if (!tracking) return
        // Nothing to do without an active quest where its boss can be killed
        val active = dropType()?.takeIf { inCorrectArea(it) }
        if (active == null) {
            inventoryCounts = null
            return
        }
        val second = now() / 1000
        if (second != lastSecond) {
            lastSecond = second
            AuctionData.tick()
        }
        if (ticks % 10 != 0) return
        val player = mc.player ?: return
        // Inventory difference (no menu open: items moved from chests / storage don't count)
        val counts = HashMap<String, Int>()
        // Armor / offhand (slots 36-40): an item taken off into the inventory isn't a new one (SkyHanni)
        val worn = HashMap<String, Int>()
        val inventory = player.inventory
        for (i in 0 until 41.coerceAtMost(inventory.containerSize)) {
            val stack = inventory.getItem(i)
            if (stack.isEmpty) continue
            val plain = SkyBlockData.stripColor(stack.hoverName.string).replace(amountSuffix, "").trim()
            val name = if (plain.startsWith("[Lvl ")) petName(stack, plain) ?: plain else plain
            (if (i < 36) counts else worn).merge(name, stack.count, Int::plus)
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
            for ((itemName, before) in previous) {
                // Put on as armor: not dropped
                val putOn = ((worn[itemName] ?: 0) - (previousWorn[itemName] ?: 0)).coerceAtLeast(0)
                val lostNow = before - (counts[itemName] ?: 0) - putOn
                // Used up by a craft, not dropped
                if (crafted.any { it.contains(itemName, ignoreCase = true) }) continue
                if (lostNow > 0) dropGuard.lost(itemName, lostNow.toLong())
            }
        }
        if (!countable) return
        val type = active
        if (!inCorrectArea(type)) return
        for ((itemName, count) in counts) {
            val takenOff = ((previousWorn[itemName] ?: 0) - (worn[itemName] ?: 0)).coerceAtLeast(0)
            val gained = count - (previous[itemName] ?: 0) - takenOff
            if (gained <= 0 || itemName in crafted || dev.ice.utils.ItemGainGuard.inventoryGainIgnored(itemName)) continue
            val name = countedName(type, itemName) ?: continue
            val left = dropGuard.consume(itemName, gained.toLong())
            if (left > 0) addFromPickup(type, name, left)
        }
    }

    // ---------------- Summary ----------------

    class Entry(val name: String, val amount: Long, val timesGained: Long, val value: Double?)
    class Summary(
        val entries: List<Entry>,
        val itemsValue: Double,
        val coins: Long,
        val spawnCost: Long,
        /** [coins] and [spawnCost] are Motes (Vampire), not part of [profit]. */
        val motes: Boolean,
        val bosses: Long,
        val profit: Double,
        val perBoss: Double,
    )

    /** Items counted at their NPC price from the Hypixel API (Hazmat Enderman, Inferno drops nobody buys for more). */
    private val npcOnly = setOf(
        "Hazmat Enderman",
        "Wisp's Ice-Flavored Water",
        "Wisp's Ice-Flavored Water I Splash Potion",
        "Bundle of Magma Arrows",
        "Scorched Books",
        "Kelvin Inverter",
    )

    fun price(data: SlayerProfitData, name: String): Double? {
        // Always their NPC price
        if (name in npcOnly) return PriceData.npcPrice(data.itemIds[name] ?: PriceData.idForName(name))
        // Unfanged Vampire Part isn't sold itself: it is worth a Vampire Dentist Relic (lowest BIN)
        if (name == "Unfanged Vampire Part") return AuctionData.lowestBin("VAMPIRE_DENTIST_RELIC")
        // Dyes are auction items (DYE_MATCHA...): always lowest BIN; old saves may hold a wrong id ("MATCHA_DYE")
        PriceData.dyeId(name)?.let { id ->
            data.itemIds[name] = id
            return AuctionData.lowestBin(id)
        }
        val id = data.itemIds[name] ?: PriceData.idForName(name)
        if (!PriceData.onBazaar(id)) AuctionData.lowestBin(id)?.let { return it }
        return PriceData.price(id, config.priceSource)
    }

    fun summary(type: String = currentType()): Summary {
        val data = shown(type)
        fix(data)
        val entries = data.items.map { (name, item) -> Entry(name, item.amount, item.timesGained, price(data, name)?.let { it * item.amount }) }
            .sortedByDescending { it.value ?: -1.0 }
        val itemsValue = entries.sumOf { it.value ?: 0.0 }
        val motes = usesMotes(type)
        val profit = if (motes) itemsValue else itemsValue + data.coins - data.spawnCost
        return Summary(entries, itemsValue, data.coins, data.spawnCost, motes, data.bosses, profit, if (data.bosses > 0) profit / data.bosses else 0.0)
    }

    // ---------------- HUD ----------------

    override fun isEnabled() = tracking && config.showHud

    override fun shownInEditor() = isEnabled() && islands.keys.any { inCorrectArea(it) }

    /** The type whose HUD is shown now (quest active where its boss is killed), else null. */
    private fun hudType(): String? {
        if (!isEnabled()) return null
        val type = activeType ?: return null
        return type.takeIf { inCorrectArea(it) }
    }

    override fun lines(): List<HudLine> {
        // With a menu open it is drawn on top of it instead, with the Session / Total switch (like Pest Profit)
        if (mc.gui.screen() is net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>) return emptyList()
        return hudType()?.let { draw(it) }.orEmpty()
    }

    override val perfLabel = "slayer profit"

    override fun inventoryDisplay(screen: net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<*>): dev.ice.render.InventoryHud.Display? {
        val type = hudType() ?: return null
        val lines = draw(type)
        val prefix = "§7Show: "
        val session = if (config.showSession) "§b§l[Session]" else "§7Session"
        val total = if (!config.showSession) "§b§l[Total]" else "§7Total"
        val switch = HudLine("$prefix$session §8| $total")
        return dev.ice.render.InventoryHud.Display(
            lines + switch,
            listOf(
                dev.ice.render.InventoryHud.Button(lines.size, prefix, session) { setSession(true) },
                dev.ice.render.InventoryHud.Button(lines.size, "$prefix$session §8| ", total) { setSession(false) },
            ),
        )
    }

    override fun previewLines() = listOf(
        HudLine("§e§lRevenant Profit Tracker §7(Total)"),
        HudLine(" §7120x §fRevenant Flesh§7: §6180k"),
        HudLine(" §71x §5Scythe Blade§7: §65.2M"),
        HudLine(" §6Mob Kill Coins§7: §612k"),
        HudLine(" §7Spawn Costs: §c-1.2M"),
        HudLine("§7Bosses killed: §e24"),
        HudLine("§eTotal Profit: §64,190,000 coins"),
        HudLine("§ePer boss: §6174k"),
    )

    private fun draw(type: String): List<HudLine> = buildList {
        val sum = summary(type)
        val fmt = PestProfitTracker::shortFormat
        add(HudLine("§e§l$type Profit Tracker " + if (config.showSession) "§7(Session)" else "§7(Total)"))
        val max = config.maxItemLines.coerceIn(1, 15)
        for ((index, entry) in sum.entries.withIndex()) {
            if (index >= max) break
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            add(HudLine("§7${entry.amount.addSeparators()}x ${PriceData.rarityColor(entry.name)}${entry.name}§7: $value", smallIcon = dev.ice.utils.ItemIcons.hudIcon(entry.name)))
        }
        if (sum.entries.size > max) add(HudLine(" §8+${sum.entries.size - max} more"))
        if (sum.motes) {
            if (sum.coins > 0) add(HudLine("§dMob Kill Motes§7: §d${fmt(sum.coins.toDouble())}"))
            if (sum.spawnCost > 0) add(HudLine(" §7Spawn Costs: §c-${fmt(sum.spawnCost.toDouble())} Motes"))
        } else {
            if (sum.coins > 0) add(HudLine("§6Mob Kill Coins§7: §6${fmt(sum.coins.toDouble())}", smallIcon = dev.ice.utils.ItemIcons.hudCoins))
            if (sum.spawnCost > 0) add(HudLine(" §7Spawn Costs: §c-${fmt(sum.spawnCost.toDouble())}"))
        }
        add(HudLine("§7Bosses killed: §e${sum.bosses.addSeparators()}"))
        val color = if (sum.profit >= 0) "§6" else "§c"
        add(HudLine("§eTotal Profit: $color${sum.profit.addSeparators()} coins"))
        add(HudLine("§ePer boss: §6${fmt(sum.perBoss)}"))
    }
}
