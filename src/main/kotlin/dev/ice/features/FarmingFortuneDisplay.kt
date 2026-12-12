package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.FarmingFortuneConfig
import dev.ice.data.CropType
import dev.ice.data.FarmingFortuneTabState
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import dev.ice.utils.addSeparators
import dev.ice.utils.firstMatcher
import dev.ice.utils.formatDuration
import dev.ice.utils.groupOrNull
import dev.ice.utils.now
import java.util.regex.Pattern
import kotlin.math.floor

/**
 * Перенос at.hannibal2.skyhanni.features.garden.FarmingFortuneDisplay (только сам дисплей).
 * Фортуна берётся из Stats-виджета таб-листа, бонус вредителей — из Pests-виджета.
 */
object FarmingFortuneDisplay : HudFeature {
    private val config: FarmingFortuneConfig get() = Config.farming.farmingFortune

    override val label = "True Farming Fortune"
    override val position get() = config.position
    override val defaultPosition get() = FarmingFortuneConfig.DEFAULT_POSITION

    // \D*? вместо иконки ☘ (), чтобы паттерн не ломался от ресурс-паков

    /** " Farming Fortune: ☘1234" */
    private val universalTabFortunePattern = Pattern.compile("\\s*Farming Fortune: \\D*?(?<fortune>[\\d,]+)")

    /** " Wheat Fortune: ☘123" */
    private val cropSpecificTabFortunePattern by lazy {
        Pattern.compile("\\s*(?<crop>${CropType.namePattern}) Fortune: \\D*?(?<fortune>[\\d,]+)")
    }

    /** " Bonus Pest Chance: ൠ25" */
    private val bonusPestChancePattern = Pattern.compile("\\s*Bonus Pest Chance: \\D*?(?<bpc>[\\d.,]+)")

    /** " Bonus: INACTIVE" / " Bonus: +200☘ 29m" / " Bonus: +200☘ 5m 2s" */
    private val pestFortuneBuffPattern =
        Pattern.compile("\\s*Bonus: (?<inactive>INACTIVE)?(?:\\+(?<fortune>\\d+)\\D*? (?<time>.*))?.*")

    private var display = emptyList<HudLine>()

    private var lastToolSwitch = 0L
    private var lastHeldId: String? = null

    /** В SkyHanni хранится в профиле; здесь только на время сессии. */
    private val latestFF = mutableMapOf<CropType, Double>()

    private var tabFortuneUniversal = 0.0
    private var tabFortuneCrop = 0.0
    private var bonusPestChance = 0.0

    private var foundTabUniversalFortune = false
    private var foundTabCropFortune = false
    private var firstToolHeldTime = 0L
    private var pestBonusExpireTime = 0L
    private var hasWarnedPestBonus = true
    private var pestBonusFortune = 0

    override fun isEnabled() = SkyBlockData.inGarden && config.enabled

    override fun shownInEditor() = isEnabled()

    override fun lines(): List<HudLine> {
        if (!isEnabled()) return emptyList()
        if (config.onlyWithFarmingTool && !Garden.hasFarmingToolInHand()) return emptyList()
        return display
    }

    override fun previewLines() = listOf(
        HudLine("§6Farming Fortune§7: §e1,750", CropType.WHEAT.icon),
        HudLine("§eBonus: §6+200☘ §b29m"),
    )

    override fun onDataUpdate() {
        if (!SkyBlockData.inGarden) return
        SkyBlockData.widget("Stats")?.let { checkStats(it) }
        SkyBlockData.widget("Pests")?.let { checkPests(it) }

        val held = SkyBlockData.heldItemId
        if (held != lastHeldId) {
            lastHeldId = held
            lastToolSwitch = now()
            if (firstToolHeldTime == 0L && Garden.hasFarmingToolInHand()) firstToolHeldTime = now()
        }
    }

    override fun onTick(ticks: Int) {
        if (ticks % 2 == 0 && SkyBlockData.inGarden) update()
    }

    override fun onWorldChange() {
        display = emptyList()
        foundTabUniversalFortune = false
        foundTabCropFortune = false
        firstToolHeldTime = 0L
    }

    private fun checkPests(lines: List<String>) {
        pestFortuneBuffPattern.firstMatcher(lines) {
            val inactive = groupOrNull("inactive")
            val time = groupOrNull("time")?.let { PestCooldownDisplay.getTablistEndTime(it, pestBonusExpireTime) }
            val fortune = groupOrNull("fortune")?.toIntOrNull()

            if (inactive != null) {
                pestBonusExpireTime = 0L
                pestBonusFortune = 0
                if (!hasWarnedPestBonus) pestBuffExpireWarning()
            } else if (time != null && fortune != null) {
                hasWarnedPestBonus = false
                pestBonusFortune = fortune
                pestBonusExpireTime = time
            }
        }
    }

    private fun checkStats(lines: List<String>) {
        universalTabFortunePattern.firstMatcher(lines) {
            tabFortuneUniversal = group("fortune").replace(",", "").toDouble()
            foundTabUniversalFortune = true
        }
        cropSpecificTabFortunePattern.firstMatcher(lines) {
            val crop = CropType.getByName(group("crop")) ?: return@firstMatcher
            tabFortuneCrop = group("fortune").replace(",", "").toDouble()
            FarmingFortuneTabState.currentCrop = crop
            foundTabCropFortune = true
            if (Garden.cropInHand == crop) latestFF[crop] = getCurrentFarmingFortune()
        }
        bonusPestChancePattern.firstMatcher(lines) {
            bonusPestChance = group("bpc").replace(",", "").toDoubleOrNull() ?: 0.0
        }
    }

    private fun pestBuffExpireWarning() {
        if (config.bonusFortuneChat) {
            Chat.send("§cPest fortune buff has expired! §7(/call Phillip or /plottp barn)")
        }
        if (config.bonusFortuneTitle) {
            TitleOverlay.show("§cPest Fortune Buff Has Expired!")
            Sounds.playWarning(dev.ice.utils.Sounds.Alert.FORTUNE_BUFF)
        }
        hasWarnedPestBonus = true
    }

    private fun update() {
        val inGardenFor = now() - SkyBlockData.inGardenSince
        display = if (inGardenFor > 5_000 && !foundTabUniversalFortune) {
            drawMissingFortuneDisplay(cropFortune = false)
        } else if (firstToolHeldTime != 0L && now() - firstToolHeldTime > 10_000 && !foundTabCropFortune) {
            drawMissingFortuneDisplay(cropFortune = true)
        } else {
            drawDisplay()
        }
    }

    private fun drawDisplay(): List<HudLine> = buildList {
        val cropInHand = Garden.cropInHand
        val currentCrop = FarmingFortuneTabState.currentCrop
        val displayCrop = cropInHand ?: currentCrop ?: return@buildList

        var recentlySwitchedTool = now() - lastToolSwitch < 1_500
        val wrongTabCrop = cropInHand != null && cropInHand != currentCrop
        val ffReduction = getPestFFReduction()

        val farmingFortune = if (wrongTabCrop) {
            recentlySwitchedTool = false
            latestFF[displayCrop] ?: -1.0
        } else {
            getCurrentFarmingFortune()
        }

        val farmingFortuneText = if (config.compactFormat) "§6FF§7: " else "§6Farming Fortune§7: "
        val fortuneColorCode = if (ffReduction > 0) "§c" else "§e"
        val fortuneAmount = if (!recentlySwitchedTool && farmingFortune != -1.0) {
            farmingFortune.addSeparators()
        } else {
            "§7" + (latestFF[displayCrop]?.addSeparators() ?: "?")
        }

        val latest = if (farmingFortune != -1.0) " latest" else ""
        val wrongTabCropText = "§cBreak §e${cropInHand?.cropName}§c to see$latest fortune!"

        val mainText = if (!wrongTabCrop || !config.compactFormat) {
            farmingFortuneText + fortuneColorCode + fortuneAmount
        } else {
            "$farmingFortuneText§c???"
        }
        add(HudLine(mainText, displayCrop.icon))

        if (config.showPestBonusFortune) add(HudLine(pestBuffString()))

        if (ffReduction > 0) {
            add(
                HudLine(
                    if (config.compactFormat) "§cPests: §7-§e$ffReduction%"
                    else "§cPests are reducing your fortune by §e$ffReduction%§c!",
                ),
            )
        }

        if (wrongTabCrop && !config.hideMissingFortuneWarnings && !config.compactFormat) {
            add(HudLine(wrongTabCropText))
        }
    }

    private fun pestBuffString(): String {
        val bonusInfo = if (pestBonusExpireTime <= now()) {
            "§cInactive!"
        } else {
            "§6+$pestBonusFortune☘ §b${formatDuration(pestBonusExpireTime - now())}"
        }
        return if (config.compactFormat) bonusInfo else "§eBonus: $bonusInfo"
    }

    private fun drawMissingFortuneDisplay(cropFortune: Boolean): List<HudLine> {
        if (config.hideMissingFortuneWarnings) return emptyList()
        val text = when {
            config.compactFormat -> "§cMissing FF!"
            cropFortune -> "§cMissing Crop Fortune! Enable The Stats Widget"
            else -> "§cNo Farming Fortune Found! Enable The Stats Widget"
        }
        return listOf(HudLine(text), HudLine("§7/widget → Stats Widget"))
    }

    /** Штраф к фортуне от вредителей — таблица из SkyHanni. */
    private fun getPestFFReduction(): Int {
        val pests = (PestTracker.totalPests - floor(bonusPestChance / 100).toInt()).coerceAtLeast(0)
        return when (pests) {
            in 0..3 -> 0
            4 -> 5
            5 -> 15
            6 -> 30
            7 -> 50
            else -> 75
        }
    }

    fun getCurrentFarmingFortune() = tabFortuneUniversal + tabFortuneCrop
}
