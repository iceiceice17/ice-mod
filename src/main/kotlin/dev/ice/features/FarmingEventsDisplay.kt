package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.FarmingEventsConfig
import dev.ice.data.FarmingEventsData
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.ItemIcons
import dev.ice.utils.Sounds
import dev.ice.utils.formatDuration
import dev.ice.utils.now

/**
 * Farming -> Events: current and next Jacob's Farming Contest (SkyHanni GardenNextJacobContest) and
 * current and next Harvest Feast crops (SkyHanni HarvestFeastManager). Data: eliteskyblock.com, like SkyHanni.
 */
object FarmingEventsDisplay : HudFeature {
    private val config: FarmingEventsConfig get() = Config.farming.events

    override val label = "Farming Events"
    override val position get() = config.position
    override val defaultPosition get() = FarmingEventsConfig.DEFAULT_POSITION

    private var display = emptyList<HudLine>()
    private var warnedContest = 0L
    private var lastSecond = 0L

    private fun anyEnabled() = config.jacob || config.harvestFeast

    /** In the Garden, or anywhere on Hypixel with "Show outside Garden". */
    private fun shownHere() = SkyBlockData.inGarden || (config.showOutsideGarden && SkyBlockData.scoreboardLines.isNotEmpty())

    override fun isEnabled() = anyEnabled() && shownHere()

    override fun shownInEditor() = isEnabled()

    override fun lines(): List<HudLine> = if (isEnabled()) display else emptyList()

    override fun previewLines() = listOf(
        HudLine("§e§lJacob's Contest"),
        cropLine("§aNow: ", listOf("Wheat", "Carrot", "Potato"), "12m 3s", "Carrot"),
        cropLine("§eNext: ", listOf("Melon", "Cactus", "Cocoa Beans"), "in 47m"),
        HudLine("§6§lHarvest Feast"),
        cropLine("§aIn-season: ", listOf("Wheat", "Melon", "Pumpkin", "Carrot"), "2h 5m"),
        cropLine("§eNext: ", listOf("Potato", "Cactus", "Nether Wart", "Mushroom"), "in 2h 5m"),
    )

    override fun onTick(ticks: Int) {
        if (!anyEnabled()) return
        val second = now() / 1000
        if (second == lastSecond) return
        lastSecond = second
        FarmingEventsData.tick(config.jacob, config.harvestFeast)
        if (config.jacob && config.contestWarning) checkWarning()
        display = buildDisplay()
    }

    // ---------------- Jacob ----------------

    /** Boosted crop from the "Jacob's Contest" tab widget (" ☘ Wheat"), SkyHanni tryUpdateBoostedCrop. */
    private fun boostedCrop(): String? =
        SkyBlockData.widget("Jacob's Contest")?.firstNotNullOfOrNull { line ->
            line.trim().takeIf { it.startsWith("☘") }?.removePrefix("☘")?.trim()
        }

    private fun crops(list: List<String>, boosted: String? = null) =
        list.joinToString("§7, ") { (if (it == boosted) "§6" else "§f") + it }

    /** "Label [crop icons] (time)" like SkyHanni; the boosted crop is underlined in gold. */
    private fun cropLine(label: String, list: List<String>, time: String, boosted: String? = null) =
        HudLine(label, icons = list.map { ItemIcons.vanilla(it) }, suffix = " §7($time)", highlight = list.indexOf(boosted))

    private fun jacobLines(): List<HudLine> {
        val time = now()
        val lines = mutableListOf(HudLine("§e§lJacob's Contest"))
        val contests = FarmingEventsData.contests
        if (contests.isEmpty()) {
            lines += HudLine(if (FarmingEventsData.lastError != null) "§cCouldn't load contests" else "§7Loading contests...")
            return lines
        }
        val boosted = boostedCrop()
        val active = contests.firstOrNull { time in it.start until it.end }
        val next = contests.firstOrNull { it.start > time }
        if (active != null) lines += cropLine("§aNow: ", active.crops, formatDuration(active.end - time), boosted)
        if (next != null) {
            // The tab shows the boosted crop of the upcoming contest only while no contest is running
            lines += cropLine("§eNext: ", next.crops, "in " + formatDuration(next.start - time), if (active == null) boosted else null)
        } else {
            lines += HudLine("§7No more contests known this year")
        }
        return lines
    }

    private fun checkWarning() {
        val time = now()
        val next = FarmingEventsData.contests.firstOrNull { it.start > time } ?: return
        if (next.start == warnedContest) return
        if (next.start - time > config.contestWarningTime.coerceIn(10, 600) * 1000L) return
        warnedContest = next.start
        TitleOverlay.show("§eFarming Contest!", 2_000)
        Chat.send("§eNext farming contest: ${crops(next.crops)} §7(in ${formatDuration(next.start - time)})")
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.CONTEST)
    }

    // ---------------- Harvest Feast ----------------

    private fun feastLines(): List<HudLine> {
        val time = now()
        val lines = mutableListOf(HudLine("§6§lHarvest Feast"))
        if (!FarmingEventsData.feastActive()) {
            lines += HudLine("§7No feast right now")
            return lines
        }
        if (FarmingEventsData.feastOutdated()) {
            lines += HudLine("§cFeast data isn't available yet")
            return lines
        }
        lines += cropLine("§aIn-season: ", FarmingEventsData.currentCrops(), formatDuration(FarmingEventsData.currentEnds() - time))
        FarmingEventsData.nextCrops()?.let { (start, crops) ->
            lines += cropLine("§eNext: ", crops, "in " + formatDuration(start - time))
        }
        return lines
    }

    private fun buildDisplay(): List<HudLine> = buildList {
        if (config.jacob) addAll(jacobLines())
        if (config.harvestFeast) addAll(feastLines())
    }
}
