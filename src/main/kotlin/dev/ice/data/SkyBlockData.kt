package dev.ice.data

import dev.ice.Ice.mc
import net.minecraft.client.multiplayer.PlayerInfo
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.scores.DisplaySlot

/**
 * Упрощённая замена TabListData / TabWidget / ScoreboardData / IslandType из SkyHanni.
 * Читает таб-лист и скорборд раз в 10 тиков и делит таб на виджеты ("Pests:", "Stats:", ...).
 */
object SkyBlockData {
    private val colorCodeRegex = Regex("§.")

    var tabLines: List<String> = emptyList()
        private set

    /** Ключ: заголовок виджета без двоеточия ("Pests", "Stats", "Area"). Значение: строки виджета вместе с заголовком. */
    var widgets: Map<String, List<String>> = emptyMap()
        private set

    var scoreboardLines: List<String> = emptyList()
        private set

    var inGarden = false
        private set

    var inGardenSince = 0L
        private set

    /** Visiting someone else's island: the scoreboard title says "GUEST" (SkyHanni HypixelData / GARDEN_GUEST). */
    var isGuest = false
        private set

    /** Your own Garden (not visiting another player's). */
    val inOwnGarden get() = inGarden && !isGuest

    fun stripColor(text: String) = text.replace(colorCodeRegex, "")

    fun widget(name: String): List<String>? = widgets[name]

    fun isWidgetActive(name: String) = widgets.containsKey(name)

    fun onWorldChange() {
        inGarden = false
        inGardenSince = 0L
        isGuest = false
        tabLines = emptyList()
        widgets = emptyMap()
        currentIsland = null
        stableIsland = null
        scoreboardLines = emptyList()
    }

    fun update() {
        readTabList()
        readScoreboard()
        val island = computeIsland()
        currentIsland = island
        val time = System.currentTimeMillis()
        if (island != null) {
            stableIsland = island
            lastIslandAt = time
        } else if (time - lastIslandAt >= 5_000) {
            stableIsland = null
        }
        val wasInGarden = inGarden
        inGarden = computeInGarden()
        if (inGarden && !wasInGarden) inGardenSince = System.currentTimeMillis()
    }

    private val tabComparator = compareBy<PlayerInfo>(
        { it.gameMode == GameType.SPECTATOR },
        { it.team?.name.orEmpty() },
        { it.profile.name() },
    )

    private fun readTabList() {
        val player = mc.player ?: return
        val overlay = mc.gui.hud.tabList
        val infos = player.connection.onlinePlayers.sortedWith(tabComparator).take(80)
        tabLines = infos.map { stripColor(overlay.getNameForDisplay(it).string) }
        widgets = parseWidgets(tabLines)
    }

    /**
     * Заголовки виджетов таб-листа — из TabWidget в SkyHanni.
     * Как и в SkyHanni, виджет — это всё от его заголовка до следующего известного заголовка
     * (пустые строки пропускаются), а не до пустой строки.
     */
    private val widgetHeaderPatterns: Regex = listOf(
        "Players \\(\\d+\\)", "Info", "(?:Area|Dungeon): .*", "Server: .*", "Gems: .*", "Fairy Souls: \\d+/\\d+",
        "Profile: .*", "SB Level: \\[\\d+] \\d+.*", "Bank: .*", "Interest: .*", "Soulflow: .*", "Pet:", "Pet Training:",
        "Kat: .*", "Fire Sales: .*", "Election: .*", "Event: .*", "Skills: ?[\\d.]*", "Stats:", "Guests \\(\\d+\\)",
        "Coop .*", "Island", "Minions: \\d+/\\d+", "Island closes in: .*", "North Stars: \\d+", "Collection:",
        "Jacob's Contest:.*", "Slayer:", "Daily Quests:", "Active Effects: \\(\\d+\\)", "Bestiary:", "Essence:.*",
        "Forges:", "Timers:", "Opened Rooms: \\d+", "Party:.*", "Trapper:", "Commissions:", "Powders:", "Crystals:",
        "Unclaimed chests: \\d+", "(?:Thunder|Rain): .*", "Broodmother: .*", "Eyes placed: \\d.*|Dragon spawned!|Egg respawning!",
        "Protector: .*", "Dragon: \\([^)]*\\)", "Volcano: \\S+", "(?:Barbarian|Mage) Reputation:", "Faction Quests:",
        "Trophy Fish:", "Good to know:", "Shen: \\(.*\\)", "Advertisement:", "Composter:", "Garden Level: .*", "Copper: .+", "Brass: .+",
        "Sowdust: .+", "Pests:", "Pest Traps: \\d+/\\d+", "Full Traps: .*", "No Bait: .*", "Visitors: \\(\\d+\\)",
        "Crop Milestones:", "Crystals: \\d+", "Pet Sitter:.*", "Dungeons:", "Puzzles: \\(\\d+\\)", "Party \\(\\d+\\)",
        "Player Stats", "Skills: \\w+ \\d+: [\\d.]+%", "Account Info", "Dungeon Stats", "Frozen Corpses:", "Scrap: \\d/\\d",
        "Event Trackers:", "Agatha's Contest:.*", "Miria's Contest:.*", "\\w+ Beacon: \\d+ Stacks?", "Salts:", "\\w+ Whispers: .*", "Pity:",
    ).joinToString("|") { "(?:$it)" }.let { Regex(it) } // one regex instead of 70 per line

    private val playersHeader = Regex("Players \\(\\d+\\)")

    private fun isWidgetHeader(line: String) = widgetHeaderPatterns.matches(line)

    /** Имя виджета для поиска: "Pests:" -> "Pests", "Area: Garden" -> "Area", "Players (5)" -> "Players". */
    private fun widgetKey(header: String) = header.substringBefore(":").substringBefore(" (").trim()

    private fun parseWidgets(rawLines: List<String>): Map<String, List<String>> {
        // Как filterTabList в SkyHanni: повторные заголовки колонок "Players (n)" и "Info" убираются,
        // чтобы виджет, перешедший в следующую колонку, не обрывался
        val lines = rawLines.toMutableList()
        var playersSeen = false
        var infoSeen = false
        val removeIndexes = mutableListOf<Int>()
        for (index in listOf(0, 20, 40, 60)) {
            val header = rawLines.getOrNull(index) ?: continue
            when {
                playersHeader.matches(header) -> if (playersSeen) removeIndexes += index else playersSeen = true
                header == "Info" -> if (infoSeen) removeIndexes += index else infoSeen = true
            }
        }
        removeIndexes.sortedDescending().forEach { lines.removeAt(it) }

        val result = linkedMapOf<String, MutableList<String>>()
        var current: MutableList<String>? = null
        for (line in lines) {
            if (line.isBlank()) continue
            if (isWidgetHeader(line.trim())) {
                current = result.getOrPut(widgetKey(line.trim())) { mutableListOf() }
            }
            current?.add(line)
        }
        return result
    }

    /**
     * On the Hypixel Alpha network: the last scoreboard line is the server address, "alpha.hypixel.net" there
     * instead of "www.hypixel.net". Kept while the scoreboard has no address line (loading, world change).
     */
    @Volatile
    var isAlpha = false
        private set

    /** Re-reads only the scoreboard (cheap), for features that need it more often than every 5 ticks. */
    fun refreshScoreboard() = readScoreboard()

    private fun readScoreboard() {
        val scoreboard = mc.level?.scoreboard ?: return
        val objective = scoreboard.getDisplayObjective(DisplaySlot.SIDEBAR)
        if (objective == null) {
            scoreboardLines = emptyList()
            isGuest = false
            return
        }
        isGuest = runCatching { stripColor(objective.displayName.string).contains("GUEST") }.getOrDefault(false)
        scoreboardLines = scoreboard.listPlayerScores(objective)
            .sortedByDescending { it.value() }
            .map { entry ->
                val team = scoreboard.getPlayersTeam(entry.owner())
                val prefix = team?.playerPrefix?.string.orEmpty()
                val suffix = team?.playerSuffix?.string.orEmpty()
                stripColor(prefix + suffix)
            }
        scoreboardLines.lastOrNull { it.contains("hypixel.net", ignoreCase = true) }?.let {
            isAlpha = it.contains("alpha.hypixel.net", ignoreCase = true)
        }
    }

    /**
     * Текущий остров по таб-листу: "Area: Hub" -> "Hub", в данже "Dungeon: Catacombs" -> "Catacombs".
     * null — остров неизвестен (не SkyBlock или таб ещё не загрузился).
     */
    // Read once per tab list update (4 times a second), not on every call: render / particle / weather hooks ask
    // many times a frame
    @Volatile
    var currentIsland: String? = null
        private set

    private fun computeIsland(): String? {
        val line = widget("Area")?.firstOrNull() ?: widget("Dungeon")?.firstOrNull() ?: return null
        return line.substringAfter(":").trim().ifEmpty { null }
    }

    private var lastIslandAt = 0L

    /**
     * [currentIsland], but the last known one for up to 5 s while the tab list has no "Area" line
     * (it blinks out on updates): features that clear themselves without an island don't flicker.
     */
    @Volatile
    var stableIsland: String? = null
        private set

    private fun computeInGarden(): Boolean {
        val area = widget("Area")?.firstOrNull()
        if (area != null) return area.contains("Garden")
        return scoreboardLines.any { it.contains("The Garden") || it.contains("Plot - ") }
    }

    /** SkyBlock ID предмета (поле "id" в custom_data), как getInternalName() в SkyHanni. */
    fun skyBlockId(stack: ItemStack?): String? {
        if (stack == null || stack.isEmpty) return null
        val data = stack.get(DataComponents.CUSTOM_DATA) ?: return null
        // copyTag() copies the whole NBT: cache the id per item data (the held item is checked every frame)
        idCache[data]?.let { return it.ifEmpty { null } }
        val id = data.copyTag().getString("id").orElse(null)
        if (idCache.size > 512) idCache.clear()
        idCache[data] = id.orEmpty()
        return id
    }

    /** Item custom data (compared by identity) -> SkyBlock id ("" = none). */
    private val idCache = java.util.IdentityHashMap<Any, String>()

    val heldItemId: String? get() = skyBlockId(mc.player?.mainHandItem)
}
