package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.PestDisplayConfig
import dev.ice.config.WhenToShow
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.utils.pluralize

/**
 * Перенос дисплея из at.hannibal2.skyhanni.features.garden.pests.PestFinder.
 * Клики по строкам (телепорт) не переносились.
 * Подсветка участков в мире не переносилась.
 */
object PestDisplay : HudFeature {
    private val config: PestDisplayConfig get() = Config.farming.pestDisplay

    override val label = "Pest Finder"
    override val position get() = config.position
    override val defaultPosition get() = PestDisplayConfig.DEFAULT_POSITION

    override fun isEnabled() = SkyBlockData.inOwnGarden && config.enabled

    override fun shownInEditor() = config.enabled && config.showHud && SkyBlockData.inOwnGarden

    override fun lines(): List<HudLine> {
        if (!isEnabled() || !config.showHud || !shouldShowBasedOnHeldItem()) return emptyList()
        // Built live every frame (cheap), so spawns / kills from chat show up instantly
        return drawDisplay()
    }

    override fun previewLines() = listOf(
        HudLine("§6Total pests: §e3§6/§e8"),
        HudLine("§e2 §cpests §7in §bwheat"),
        HudLine("§e1+? §cpest §7in §b12"),
    )

    private fun drawDisplay(): List<HudLine> = buildList {
        add(HudLine("§6Total pests: §e${PestTracker.totalPests}§6/§e${PestTracker.MAX_PESTS}"))

        val infested = PestTracker.getInfestedPlots()
        for (plot in infested) {
            val pests = plot.pests
            val count = if (plot.isPestCountInaccurate) "1+?" else pests.toString()
            add(HudLine("§e$count §c${pluralize(pests, "pest")} §7in §b${plot.name}"))
        }

        if (infested.isEmpty() && PestTracker.totalPests != 0) {
            add(HudLine("§e${PestTracker.totalPests} §6Bugged pests!"))
            add(HudLine("§cTry opening your plots menu (/desk)"))
            add(HudLine("§cor enable Pests Widget in §e/widget."))
        }

        if (!SkyBlockData.isWidgetActive("Pests")) {
            add(HudLine("§cPests Widget not detected! Enable via /widget!"))
        }
    }

    private fun shouldShowBasedOnHeldItem(): Boolean = when (config.whenToShow) {
        WhenToShow.ALWAYS -> true
        WhenToShow.VACUUM -> Garden.hasVacuumInHand()
        WhenToShow.LASSO -> Garden.hasLassoInHand()
        WhenToShow.VACUUM_OR_LASSO -> Garden.hasVacuumInHand() || Garden.hasLassoInHand()
    }
}
