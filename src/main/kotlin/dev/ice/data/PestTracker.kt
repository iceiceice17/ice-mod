package dev.ice.data

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.features.PestCooldownDisplay
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.firstMatcher
import dev.ice.utils.matchMatcher
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import java.util.regex.Pattern
import kotlin.math.floor

/**
 * Port of SkyHanni PestApi + PestSpawn + GardenPlotApi + GardenPlot.
 *
 * - The Garden has 24 plots + the barn on a fixed 5x5 grid (plot id = position).
 * - Plot NAMES (custom names like "rose") are read from the "Configure Plots" menu (/desk), exactly like
 *   SkyHanni, and saved per profile. The scoreboard line of the plot you stand in also teaches the name,
 *   but only when you have stood well inside that plot for a moment (so a lagging scoreboard can't
 *   give a plot the wrong name).
 * - Pest spawn chat ("YUCK! 6 <pest icon> Pests have spawned in Plot - rose!") adds pests to the named plot.
 * - Tab "Pests" widget: "Alive: N" is the total, "Plots: 4, 12" lists infested plot ids.
 * - Scoreboard: "The Garden <icon> x3" (total), "Plot - rose <icon> x2" (pests in your plot), no icon = 0.
 * - Pest kill chat removes one pest from the nearest infested plot; fixPests resolves "1+?" plots.
 */
object PestTracker {
    class Plot(val id: Int, val minX: Double, val minZ: Double) {
        var pests = 0
        var isPestCountInaccurate = false
        val isBarn get() = id == 0
        val middleX get() = minX + 48
        val middleZ get() = minZ + 48

        /** GardenPlot.name: saved name, default is the id (barn: "The Barn"). */
        var name: String
            get() = savedNames()[id] ?: if (isBarn) "The Barn" else id.toString()
            set(value) {
                if (savedNames()[id] != value) {
                    savedNames()[id] = value
                    Config.save()
                }
            }

        /** A Greenhouse was placed on this plot (SkyHanni GardenPlot.greenhouse, from the "Configure Plots" menu). */
        val isGreenhouse get() = id in greenhousePlots()

        /** Name was read from /desk or learned from the scoreboard. */
        val hasKnownName get() = savedNames().containsKey(id)
    }

    const val MAX_PESTS = 8
    private const val PLOT_SIZE = 96.0
    private const val GRID_MIN = -240.0
    private const val GRID_MAX = 240.0

    /** GardenPlotApi.plotMap: rows go along Z, columns along X. */
    private val plotMap = listOf(
        listOf(21, 13, 9, 14, 22),
        listOf(15, 5, 1, 6, 16),
        listOf(10, 2, 0, 3, 11),
        listOf(17, 7, 4, 8, 18),
        listOf(23, 19, 12, 20, 24),
    )

    /** Plots sorted by id; inventorySlot as in GardenPlotApi.init ("Configure Plots" menu). */
    val plots: List<Plot>
    private val inventorySlots = HashMap<Int, Int>()

    init {
        val list = ArrayList<Plot>()
        var slot = 2
        for ((row, ids) in plotMap.withIndex()) {
            for ((col, id) in ids.withIndex()) {
                list += Plot(id, (col - 2) * PLOT_SIZE - 48, (row - 2) * PLOT_SIZE - 48)
                inventorySlots[id] = slot
                slot++
            }
            slot += 4
        }
        plots = list.sortedBy { it.id }
    }

    var totalPests = 0
        private set

    /** Time of the last pest spawn (0 = none since joining). */
    var lastPestSpawnTime = 0L

    var profileId = "default"
        private set

    private fun savedNames(): MutableMap<Int, String> =
        Config.garden.plotNames.getOrPut(profileId) { mutableMapOf() }

    private fun greenhousePlots(): MutableSet<Int> =
        Config.garden.greenhousePlots.getOrPut(profileId) { mutableSetOf() }

    fun getInfestedPlots(): List<Plot> = plots.filter { it.pests > 0 || it.isPestCountInaccurate }

    fun plotById(id: Int) = plots.firstOrNull { it.id == id }

    private fun Double.toPlotIndex(): Int? {
        if (this !in GRID_MIN..GRID_MAX) return null
        if (this >= GRID_MAX) return 4
        return floor((this - GRID_MIN) / PLOT_SIZE).toInt().coerceIn(0, 4)
    }

    fun plotAt(x: Double, y: Double, z: Double): Plot? {
        if (y !in 0.0..<256.0) return null
        val col = x.toPlotIndex() ?: return null
        val row = z.toPlotIndex() ?: return null
        return plotById(plotMap[row][col])
    }

    /** GardenPlotApi.getCurrentPlot */
    fun currentPlot(): Plot? {
        val player = mc.player ?: return null
        return plotAt(player.x, player.y, player.z)
    }

    /** GardenPlotApi.getPlotByName; a plain number falls back to the plot id if no plot uses it as a name. */
    fun plotByName(rawName: String): Plot? {
        val name = rawName.trim()
        if (name.equals("The Barn", ignoreCase = true)) return plotById(0)
        plots.firstOrNull { it.hasKnownName && it.name == name }?.let { return it }
        plots.firstOrNull { it.hasKnownName && it.name.equals(name, ignoreCase = true) }?.let { return it }
        return name.toIntOrNull()?.let { id -> plotById(id)?.takeIf { !it.hasKnownName || it.name == name } }
    }

    // ---------- Patterns (SkyHanni, colour codes removed) ----------

    /** Pest icon: U+E07F (seen in 26.3 chat) / U+E018 (SkyHanni) / ൠ (old). */
    private const val ICON = "[ൠ]"

    private val aliveTabPattern = Pattern.compile("\\s*Alive: (?<pests>\\d+).*")
    private val infestedPlotsTabPattern = Pattern.compile("\\s*Plots: (?<plots>.*)")

    /** " ⏣ The Garden <icon> x3" */
    private val pestsInScoreboardPattern = Pattern.compile("\\s*\\S?\\s*The Garden\\s*$ICON\\s*x(?<pests>\\d+)\\s*")

    /** " ⏣ The Garden" or " ⏣ Plot - rose" without pests: no pests left anywhere (PestApi.noPestsInScoreboardPattern) */
    private val noPestsInScoreboardPattern = Pattern.compile("\\s*\\S?\\s*The Garden\\s*")

    /** " ⏣ Plot - rose <icon> x2" */
    private val pestsInPlotScoreboardPattern = Pattern.compile("\\s*\\S?\\s*Plot - (?<plot>.+?)\\s*$ICON\\s*x(?<pests>\\d+)\\s*")

    /** " ⏣ Plot - rose" */
    private val noPestsInPlotScoreboardPattern = Pattern.compile("\\s*\\S?\\s*Plot - (?<plot>[^\uE07F\uE018\u0D60]+?)\\s*")

    /** "This plot has 5 <icon> Pests!" in the Configure Plots menu */
    private val pestInventoryPattern = Pattern.compile(".*This plot has (?<amount>\\d+) ?$ICON? ?Pests?!.*")
    private val plotItemNamePattern = Pattern.compile("\\s*Plot - (?<name>.+?)\\s*")

    // PestSpawn
    private val onePestPatterns = listOf(
        Pattern.compile("^\\w+! A ?$ICON? ?Pest has appeared in Plot - (?<plot>.*)!"),
        Pattern.compile("^\\w+! A ?$ICON? ?Pest has appeared in (?<plot>The Barn)!"),
    )
    private val multiplePestsPatterns = listOf(
        Pattern.compile("^\\w+! (?<amount>\\d+) ?$ICON? ?Pests? have spawned in Plot - (?<plot>.*)!"),
        Pattern.compile("^\\w+! (?<amount>\\d+) ?$ICON? ?Pests? have spawned in (?<plot>The Barn)!"),
    )
    private val offlinePestsPattern =
        Pattern.compile("^\\w+! While you were offline, ?$ICON? ?Pests? spawned in Plots (?<plots>.*)!")

    /** PestApi.pestDeathChatPattern */
    private val pestDeathPattern = Pattern.compile("^You received [\\d,]+x (?<item>.+) for killing an? (?<pest>.+)!$")

    /** PestApi.noPestsChatPattern */
    private val noPestsChatPattern = Pattern.compile("^There are not any Pests on your Garden right now!.*")

    private val profileIdPattern = Pattern.compile("^Profile ID: (?<id>[0-9a-f-]+)")

    // ---------- State ----------

    private var lastPlotId: Int? = null
    private var enteredPlotAt = 0L
    private var warnedUnknownName = false

    fun onWorldChange() {
        lastPlotId = null
        enteredPlotAt = 0L
        lastPestSpawnTime = 0L
        // Pest counts are re-read from the tab list / scoreboard on the new server.
        resetAllPests()
    }

    private fun resetAllPests() {
        totalPests = 0
        plots.forEach { it.pests = 0; it.isPestCountInaccurate = false }
    }

    /** Last spawn/kill handled from chat: the tab and scoreboard lag behind it for a moment. */
    private var lastLocalChange = 0L

    fun onDataUpdate() {
        if (!SkyBlockData.inOwnGarden) return
        trackCurrentPlot()
        readConfigurePlotsMenu()
        // Don't let the lagging tab/scoreboard undo a spawn/kill we just counted from chat
        // (otherwise the counter jumps 8 -> 7 -> 8 -> 7)
        if (System.currentTimeMillis() - lastLocalChange > 3000) {
            readTabWidget()
            readScoreboard()
        }
        fixPests()
    }

    private fun trackCurrentPlot() {
        val id = currentPlot()?.id
        if (id != lastPlotId) {
            lastPlotId = id
            enteredPlotAt = System.currentTimeMillis()
        }
    }

    /** Player has stood in the current plot for 1 s and is 2+ blocks from its borders (scoreboard caught up). */
    private fun currentPlotIsStable(): Plot? {
        val player = mc.player ?: return null
        val plot = currentPlot() ?: return null
        if (System.currentTimeMillis() - enteredPlotAt < 1000) return null
        val dx = player.x - plot.minX
        val dz = player.z - plot.minZ
        if (dx < 2 || dz < 2 || dx > PLOT_SIZE - 2 || dz > PLOT_SIZE - 2) return null
        return plot
    }

    /** GardenPlotApi/PestApi.onInventoryFullyOpened("Configure Plots"): names and exact pest counts. */
    private fun readConfigurePlotsMenu() {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return
        if (SkyBlockData.stripColor(screen.title.string).trim() != "Configure Plots") return
        val slots = screen.menu.slots
        if (slots.size < 54) return
        var changed = false
        for (plot in plots) {
            val slotIndex = inventorySlots[plot.id] ?: continue
            val stack = slots.getOrNull(slotIndex)?.item ?: continue
            if (stack.isEmpty) continue
            val itemName = SkyBlockData.stripColor(stack.hoverName.string)
            if (plot.isBarn) {
                if (!itemName.contains("Barn")) continue
            } else {
                plotItemNamePattern.matchMatcher(itemName) { plot.name = group("name") } ?: continue
            }
            if (plot.isBarn) continue
            val lore = stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string) }.orEmpty()
            // "Greenhouse Plot" in the lore (SkyHanni greenhousePlotPattern)
            val greenhouse = lore.any { it.trim() == "Greenhouse Plot" }
            if (greenhouse != plot.isGreenhouse) {
                if (greenhouse) greenhousePlots().add(plot.id) else greenhousePlots().remove(plot.id)
                Config.save()
            }
            val count = pestInventoryPattern.firstMatcher(lore) { group("amount").toInt() } ?: 0
            if (plot.pests != count || plot.isPestCountInaccurate) changed = true
            plot.pests = count
            plot.isPestCountInaccurate = false
        }
        if (changed) totalPests = maxOf(totalPests, plots.sumOf { it.pests })
    }

    private fun readTabWidget() {
        val lines = SkyBlockData.widget("Pests") ?: return

        aliveTabPattern.firstMatcher(lines) {
            totalPests = group("pests").toInt()
        }

        // PestApi.onWidgetUpdate
        infestedPlotsTabPattern.firstMatcher(lines) {
            val ids = group("plots").split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
            for (plot in plots) {
                if (plot.id in ids) {
                    if (!plot.isPestCountInaccurate && plot.pests == 0) plot.isPestCountInaccurate = true
                } else {
                    plot.pests = 0
                    plot.isPestCountInaccurate = false
                }
            }
        } ?: run {
            // Widget present but no "Plots:" line and Alive 0 -> nothing infested
            if (totalPests == 0) resetAllPests()
        }
    }

    /** PestApi.checkScoreboardLines */
    private fun readScoreboard() {
        for (line in SkyBlockData.scoreboardLines) {
            if (noPestsInScoreboardPattern.matcher(line).matches()) {
                if (totalPests != 0 || getInfestedPlots().isNotEmpty()) resetAllPests()
                return
            }

            pestsInScoreboardPattern.matchMatcher(line) {
                totalPests = group("pests").toInt()
            }

            pestsInPlotScoreboardPattern.matchMatcher(line) {
                val plot = resolveScoreboardPlot(group("plot")) ?: return@matchMatcher
                plot.pests = group("pests").toInt()
                plot.isPestCountInaccurate = false
            } ?: noPestsInPlotScoreboardPattern.matchMatcher(line) {
                val plot = resolveScoreboardPlot(group("plot")) ?: return@matchMatcher
                plot.pests = 0
                plot.isPestCountInaccurate = false
            }
        }
    }

    /**
     * Scoreboard plot name -> plot. Known names are used directly (SkyHanni getPlotByName).
     * Unknown names are learned for the plot you stand in, only once your position is stable.
     */
    private fun resolveScoreboardPlot(rawName: String): Plot? {
        val name = rawName.trim()
        val stable = currentPlotIsStable()
        if (stable != null && !stable.isBarn && stable.name != name) {
            // The plot you clearly stand in shows this name -> remember it, drop it from any other plot
            plots.filter { it !== stable && it.hasKnownName && it.name == name }.forEach { savedNames().remove(it.id) }
            stable.name = name
            return stable
        }
        return plotByName(name)
    }

    /** PestApi.fixPests: resolve "1+?" plots using the total. */
    private fun fixPests() {
        val accurateAmount = plots.filter { it.pests > 0 && !it.isPestCountInaccurate }.sumOf { it.pests }
        val inaccurate = plots.filter { it.isPestCountInaccurate }
        if (inaccurate.isEmpty() || totalPests <= 0) return
        when {
            totalPests == accurateAmount + inaccurate.size ->
                inaccurate.forEach { it.pests = 1; it.isPestCountInaccurate = false }
            inaccurate.size == 1 && totalPests > accurateAmount -> {
                inaccurate[0].pests = totalPests - accurateAmount
                inaccurate[0].isPestCountInaccurate = false
            }
        }
    }

    fun onChat(message: String) {
        profileIdPattern.matchMatcher(message) {
            profileId = group("id")
            return
        }
        if (!SkyBlockData.inOwnGarden) return

        if (noPestsChatPattern.matcher(message).matches()) {
            resetAllPests()
            return
        }

        val spawn = onePestPatterns.firstNotNullOfOrNull { p -> p.matchMatcher(message) { 1 to group("plot") } }
            ?: multiplePestsPatterns.firstNotNullOfOrNull { p ->
                p.matchMatcher(message) { group("amount").toInt() to group("plot") }
            }
        if (spawn != null) {
            onSpawn(spawn.first, listOf(spawn.second))
            return
        }
        offlinePestsPattern.matchMatcher(message) {
            onSpawn(null, group("plots").split(", ", " and "))
            return
        }

        // One kill can send several "You received" messages (SkyHanni PestProfitTracker.addKill rules):
        // Field Mouse counts only on Dung, Lunar Moth only on Enchanted Sunflower, Overclocker never
        pestDeathPattern.matchMatcher(message) {
            val item = group("item").trim()
            val pest = group("pest").trim()
            val isKill = when {
                pest.equals("Field Mouse", true) -> item.equals("Dung", true)
                pest.equals("Lunar Moth", true) -> item.equals("Enchanted Sunflower", true)
                else -> !item.contains("Overclocker", true)
            }
            if (isKill) removeNearestPest()
        }
    }

    /** PestApi.onPestSpawn */
    private fun onSpawn(amount: Int?, plotNames: List<String>) {
        lastLocalChange = System.currentTimeMillis()
        for (plotName in plotNames) {
            val plot = plotByName(plotName)
            if (plot == null) {
                if (!warnedUnknownName) {
                    warnedUnknownName = true
                    Chat.error("Unknown plot \"$plotName\". Open /desk -> Configure Plots once to load plot names.")
                }
                continue
            }
            if (amount != null) {
                if (!plot.isPestCountInaccurate) plot.pests += amount
            } else {
                plot.isPestCountInaccurate = true
            }
        }
        // SkyHanni posts PestSpawnEvent for offline spawns too (PestSpawnTimer.onPestSpawn)
        if (amount == null) PestCooldownDisplay.onPestSpawn(offline = true)
        if (amount != null) {
            totalPests = (totalPests + amount).coerceAtMost(MAX_PESTS)
            PestCooldownDisplay.onPestSpawn()
            // SkyHanni PestSpawn.showTitle: "§e3 §aPests Spawned in §bwheat§a!" for 7 seconds
            if (Config.farming.pestDisplay.spawnTitle) {
                val plotName = plotNames.firstOrNull()?.trim().orEmpty()
                val word = if (amount == 1) "Pest" else "Pests"
                TitleOverlay.show("§e$amount §a$word Spawned in §b$plotName§a!", 2_500)
            }
        }
    }

    /** PestApi.removeNearestPest: nearest infested plot to the player. */
    private fun removeNearestPest() {
        lastLocalChange = System.currentTimeMillis()
        val player = mc.player
        val plot = getInfestedPlots().minByOrNull { p ->
            if (player == null) 0.0 else {
                val dx = p.middleX - player.x
                val dz = p.middleZ - player.z
                dx * dx + dz * dz
            }
        }
        if (plot != null && !plot.isPestCountInaccurate) plot.pests = (plot.pests - 1).coerceAtLeast(0)
        totalPests = (totalPests - 1).coerceAtLeast(0)
    }
}
