package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.PestCooldownConfig
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import dev.ice.utils.firstMatcher
import dev.ice.utils.formatDuration
import dev.ice.utils.groupOrNull
import dev.ice.utils.now
import java.util.regex.Pattern

/**
 * Перенос at.hannibal2.skyhanni.features.garden.pests.PestSpawnTimer.
 * Кулдаун берётся из Pests-виджета таб-листа ровно как в SkyHanni.
 * Custom Pest Cooldown (как в SkyHanni): после появления песта кулдаун = заданное время
 * (для смены экипировки/брони, которую таб не пересчитывает), отдельное время при Finnegan.
 * Не перенесены: повторяющийся отсчёт и фильтр "сломанных блоков" для среднего времени.
 */
object PestCooldownDisplay : HudFeature {
    private val config: PestCooldownConfig get() = Config.farming.pestCooldown

    override val label = "Pest Spawn Timer"
    override val position get() = config.position
    override val defaultPosition get() = PestCooldownConfig.DEFAULT_POSITION

    /** " Cooldown: READY" / " Cooldown: 1m 58s" / " Cooldown: 1m" / " Cooldown: 58s" / " Cooldown: MAX PESTS" */
    private val pestCooldownPattern = Pattern.compile(
        "\\s*Cooldown: (?<time>\\d{1,2}[ms](?: \\d{1,2}s?)?)?(?<ready>READY)?(?<maxPests>MAX PESTS)?.*",
    )

    /** " Alive: 8" */
    private val maxPestsAlivePattern = Pattern.compile("\\s*Alive: 8")

    /** UtilsPatterns.timeAmountPattern из SkyHanni (без лет и дней). */
    private val timeAmountPattern = Pattern.compile(
        "(?:(?<h>\\d+) ?h\\w* ?)?(?:(?<m>\\d+) ?m\\w* ?)?(?:(?<s>\\d+) ?s\\w* ?)?",
    )

    private val pestSpawnTimes = mutableListOf<Long>()
    private var pestCooldownEndTime = 0L
    private var pestSpawned = false
    private var hasWarned = false
    private var hasReminderShown = false
    private var maxPests = false
    private var ready = false
    private var cooldownNotDetected = false
    private var display = emptyList<HudLine>()

    override fun isEnabled() = SkyBlockData.inOwnGarden && config.enabled

    override fun shownInEditor() = isEnabled()

    override fun lines(): List<HudLine> {
        if (!isEnabled()) return emptyList()
        if (config.onlyWithFarmingTool && !Garden.hasFarmingToolInHand()) return emptyList()
        return display
    }

    override fun previewLines() = listOf(
        HudLine("§eLast pest spawned: §b2m 10s ago"),
        HudLine("§ePest Cooldown: §b1m 58s"),
        HudLine("§eAverage time to spawn: §b4m 30s"),
    )

    override fun onDataUpdate() {
        if (!SkyBlockData.inOwnGarden) return
        readWidget()
    }

    private var lastSecond = 0L

    override fun onTick(ticks: Int) {
        if (!isEnabled()) return
        val second = now() / 1000
        if (second == lastSecond) return
        lastSecond = second
        onSecondPassed()
    }

    /** SkyHanni onIslandJoin: only the spawn time is forgotten (the end time stays, like GardenApi.pestCooldownEndTime). */
    override fun onWorldChange() {
        PestTracker.lastPestSpawnTime = 0L
        cycleMinDuration = Long.MAX_VALUE
        if (usesKeepLowest()) pestCooldownEndTime = 0L
        display = emptyList()
    }

    /** Our "keep lowest" mode; Custom Pest Cooldown and the plain timer are exactly SkyHanni. */
    private fun usesKeepLowest() = config.keepLowestCooldown && !config.customCooldown

    private fun readWidget() {
        val widgetLines = SkyBlockData.widget("Pests") ?: return
        if (!usesKeepLowest()) {
            readWidgetSkyHanni(widgetLines)
            return
        }

        val lowest = config.keepLowestCooldown && !config.customCooldown
        val last = PestTracker.lastPestSpawnTime
        // Right after a spawn the tab can still show the old state (READY) for a few seconds
        val justSpawned = last != 0L && now() - last < 10_000

        // Hypixel иногда присылает виджет не целиком, поэтому сначала проверяем максимум вредителей
        if (widgetLines.any { maxPestsAlivePattern.matcher(it).matches() }) {
            maxPests = true
            ready = false
            cooldownNotDetected = false
            // While 8 pests are alive the tab hides the cooldown, but it keeps running:
            // keep our (estimated) end time instead of forgetting it
            if (!lowest) pestCooldownEndTime = 0L
            return
        }

        val found = pestCooldownPattern.firstMatcher(widgetLines) {
            ready = groupOrNull("ready") != null
            maxPests = groupOrNull("maxPests") != null
            cooldownNotDetected = false

            if (maxPests) {
                if (!lowest) pestCooldownEndTime = 0L
                return@firstMatcher
            }
            if (ready) {
                if (!lowest) {
                    pestCooldownEndTime = 0L
                    return@firstMatcher
                }
                // A quick armor swap can flash READY for a moment: only believe it after 2 seconds
                if (readySince == 0L) readySince = now()
                val confirmed = now() - readySince >= 2_000
                if (justSpawned || !confirmed) {
                    ready = false // keep showing our time
                } else {
                    // Cycle over: mark as "Ready" (in the past) until the next pest spawns
                    pestCooldownEndTime = minOf(pestCooldownEndTime.takeIf { it != 0L } ?: Long.MAX_VALUE, now() - 1)
                }
                return@firstMatcher
            }
            readySince = 0L
            val timeText = groupOrNull("time") ?: return@firstMatcher
            val time = getTablistEndTime(timeText, pestCooldownEndTime) ?: return@firstMatcher

            // Shortest full cooldown seen in this cycle (tab end - spawn time): remembers the cooldown
            // of your pest gear even if the spawn happened while the tab showed MAX PESTS.
            // (Old-cycle values right after a spawn are tiny and filtered by the 30 s minimum.)
            if (last != 0L) {
                val duration = time - last
                if (duration in 30_000..30 * 60_000L) cycleMinDuration = minOf(cycleMinDuration, duration)
            }

            pestCooldownEndTime = when {
                // SkyHanni Custom Pest Cooldown
                config.customCooldown && last != 0L -> last + customCooldownMillis()
                // Plain SkyHanni: whatever the tab says
                !lowest -> time
                // New cycle with no estimate, or nothing known yet: take the tab value
                pestCooldownEndTime == 0L -> {
                    pestSpawned = false
                    time
                }
                // The tab shows a cooldown that matches your pest gear (not longer than your shortest
                // known cooldown): that is the real one, take it even if it is later than ours
                last != 0L && referenceDuration()?.let { time - last <= it + 5_000 } == true -> time
                // This cycle is already over: stay "Ready" until the next pest spawns. After an armor swap
                // the tab shows time again (it recalculates with the armor you wear now) - ignore it.
                pestCooldownEndTime <= now() -> pestCooldownEndTime
                // Running: a LOWER value (Mantid / pest gear put on) counts once two tab updates agree,
                // so a value flashing during a fast armor swap can't drop the timer; increases are ignored
                time < pestCooldownEndTime -> {
                    val pending = pendingLower
                    if (pending != 0L && Math.abs(time - pending) <= 3_000 && now() - pendingLowerSince >= 1_500) {
                        pendingLower = 0L
                        time
                    } else {
                        if (pending == 0L || Math.abs(time - pending) > 3_000) {
                            pendingLower = time
                            pendingLowerSince = now()
                        }
                        pestCooldownEndTime
                    }
                }
                else -> {
                    pendingLower = 0L
                    pestCooldownEndTime
                }
            }
        }
        if (found == null) cooldownNotDetected = true
    }

    /** PestSpawnTimer.onWidgetUpdate from SkyHanni, line by line. */
    private fun readWidgetSkyHanni(widgetLines: List<String>) {
        // Hypixel can sometimes send partial widget
        // so we first check if the maximum number of pests is present as a workaround
        if (widgetLines.any { maxPestsAlivePattern.matcher(it).matches() }) {
            maxPests = true
            pestCooldownEndTime = 0L
            cooldownNotDetected = false
            return
        }

        val found = pestCooldownPattern.firstMatcher(widgetLines) {
            val time = groupOrNull("time")?.let { getTablistEndTime(it, pestCooldownEndTime) }
            ready = groupOrNull("ready") != null
            maxPests = groupOrNull("maxPests") != null
            cooldownNotDetected = false

            // Custom Pest Cooldown: the tab still shows READY for a few seconds after a spawn - ignore it,
            // the timer already runs from the spawn (set in onPestSpawn)
            val last = PestTracker.lastPestSpawnTime
            if (ready && config.customCooldown && last != 0L && now() - last < 10_000) {
                ready = false
                return@firstMatcher
            }

            if (ready || maxPests) {
                pestCooldownEndTime = 0L
                return@firstMatcher
            }
            if (time == null) return@firstMatcher
            pestCooldownEndTime = when {
                // SkyHanni Custom Pest Cooldown: spawn time + your time
                config.customCooldown && last != 0L -> last + customCooldownMillis()
                // No spawn seen since joining (spawn time unknown): the tab recalculates the cooldown with the
                // armor you wear now, so keep the lowest value until the cycle ends (READY / MAX PESTS)
                config.customCooldown && pestCooldownEndTime > now() -> minOf(pestCooldownEndTime, time)
                else -> time
            }

            if (pestSpawned) {
                hasWarned = false
                hasReminderShown = false
                pestSpawned = false
            }
        }
        if (found == null) cooldownNotDetected = true
    }

    /** READY must stay for 2 s to count (fast armor swaps can flash it). */
    private var readySince = 0L
    /** A lower tab value waiting for a second tab update to confirm it. */
    private var pendingLower = 0L
    private var pendingLowerSince = 0L

    /** Shortest cooldown duration seen in the current cycle (Long.MAX_VALUE = none). */
    private var cycleMinDuration = Long.MAX_VALUE

    /** Shortest cooldown of the last cycles, saved: used as the estimate when a new cycle starts. */
    private fun referenceDuration(): Long? = Config.garden.pestCooldownHistory.minOrNull()

    /** PestSpawnTimer.onPestSpawn ([offline] = "While you were offline, ... spawned"). */
    fun onPestSpawn(offline: Boolean = false) {
        if (!usesKeepLowest()) {
            val last = PestTracker.lastPestSpawnTime
            if (last != 0L) {
                val spawnTime = now() - last
                pestSpawnTimes.add(spawnTime)
                if (config.pestSpawnChatMessage) Chat.send("Pests spawned in §b${formatDuration(spawnTime)}")
            }
            pestSpawned = true
            PestTracker.lastPestSpawnTime = now()
            if (config.customCooldown) {
                // Start the timer right away instead of waiting for the tab (shows READY for a few seconds)
                pestCooldownEndTime = now() + customCooldownMillis()
                ready = false
                maxPests = false
                hasWarned = false
                hasReminderShown = false
                pestSpawned = false
                display = drawDisplay()
            }
            return
        }
        if (offline) return
        val last = PestTracker.lastPestSpawnTime
        if (last != 0L) {
            val spawnTime = now() - last
            pestSpawnTimes.add(spawnTime)
            if (config.pestSpawnChatMessage) Chat.send("Pests spawned in §b${formatDuration(spawnTime)}")
        }
        // Remember the finished cycle's shortest cooldown (last 10 cycles)
        if (cycleMinDuration != Long.MAX_VALUE) {
            val list = Config.garden.pestCooldownHistory
            list.add(cycleMinDuration)
            while (list.size > 10) list.removeAt(0)
            Config.save()
        }
        cycleMinDuration = Long.MAX_VALUE

        pestSpawned = true
        readySince = 0L
        pendingLower = 0L
        hasWarned = false
        hasReminderShown = false
        PestTracker.lastPestSpawnTime = now()
        ready = false
        maxPests = false
        if (!config.customCooldown) {
            // New cycle. Estimate its end from your shortest recent cooldown (the tab may show MAX PESTS
            // or the cooldown of the armor you swapped to); the tab can still lower it later.
            pestCooldownEndTime = if (config.keepLowestCooldown) referenceDuration()?.let { now() + it } ?: 0L else 0L
        }
        setCustomCooldown()
    }

    /** PestSpawnTimer.getCustomCooldownTime: Finnegan's "Pest Eradicator" uses its own time. */
    private fun customCooldownMillis(): Long =
        (if (isFinneganActive()) config.customCooldownTimeFinnegan else config.customCooldownTime) * 1000L

    /**
     * SkyHanni: Perk.PEST_ERADICATOR.isActive - Finnegan's "Pest Eradicator" as a mayor perk or the minister perk,
     * from the Hypixel election API (not just "Finnegan" somewhere in the tab: the Election widget lists candidates).
     */
    private fun isFinneganActive(): Boolean =
        config.forceFinnegan || dev.ice.data.ElectionData.isPerkActive("Pest Eradicator")

    /** PestSpawnTimer.setCustomCooldown: SkyHanni runs it when the option or the time is changed. */
    private fun setCustomCooldown() {
        val last = PestTracker.lastPestSpawnTime
        if (!config.customCooldown || last == 0L) return
        pestCooldownEndTime = last + customCooldownMillis()
    }

    /** Custom cooldown settings last seen (on/off + time incl. Finnegan): a change re-applies them. */
    private var lastCustomSetting: Long? = null

    private fun onSecondPassed() {
        dev.ice.data.ElectionData.tick()
        val setting = if (config.customCooldown) customCooldownMillis() else -1L
        if (lastCustomSetting != null && setting != lastCustomSetting) setCustomCooldown()
        lastCustomSetting = setting
        display = drawDisplay()

        if (hasWarned || !config.cooldownOverWarning) return
        if (pestCooldownEndTime == 0L) return
        if (pestCooldownEndTime <= now()) {
            cooldownExpired()
            return
        }
        if (hasReminderShown) return
        if (pestCooldownEndTime - (config.cooldownWarningTime.coerceIn(0, 10) + 1) * 1000L <= now()) {
            cooldownReminder()
        }
    }

    private fun drawDisplay(): List<HudLine> = buildList {
        val last = PestTracker.lastPestSpawnTime
        if (config.showLastSpawn) {
            add(
                HudLine(
                    if (last == 0L) "§cNo pest spawned since joining."
                    else "§eLast pest spawned: §b${formatDuration(now() - last)} ago",
                ),
            )
        }

        if (config.showCooldown) {
            val text = if (!SkyBlockData.isWidgetActive("Pests")) {
                "§cPests Widget not detected! Enable via /widget!"
            } else {
                val value = when {
                    cooldownNotDetected -> "§cUnknown"
                    maxPests && pestCooldownEndTime > now() -> "§cMax Pests! §7(${formatDuration(pestCooldownEndTime - now())})"
                    maxPests -> "§cMax Pests!"
                    ready -> "§aReady!"
                    pestCooldownEndTime == 0L -> "§cUnknown"
                    pestCooldownEndTime <= now() -> "§aReady!"
                    else -> formatDuration(pestCooldownEndTime - now())
                }
                "§ePest Cooldown: §b$value"
            }
            add(HudLine(text))
        }

        if (config.showAverage && pestSpawnTimes.isNotEmpty()) {
            add(HudLine("§eAverage time to spawn: §b${formatDuration(pestSpawnTimes.average().toLong())}"))
        }
    }

    private fun cooldownExpired() {
        TitleOverlay.show("§aPests can spawn now!")
        Chat.send("§aPest cooldown is over - pests can spawn now!")
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.PEST_COOLDOWN)
        hasWarned = true
    }

    private fun cooldownReminder() {
        Chat.send("§ePests can spawn in §b${formatDuration(pestCooldownEndTime - now())}")
        TitleOverlay.show("§ePests can spawn soon!")
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.PEST_COOLDOWN)
        // В SkyHanni после напоминания второе предупреждение уже не показывается; здесь будут оба
        hasReminderShown = true
    }

    /**
     * TimeUtils.getTablistEndTime из SkyHanni: таб показывает время с задержкой и округлением,
     * поэтому новое значение принимается только если оно заметно отличается от текущего.
     */
    fun getTablistEndTime(string: String, currentEnd: Long): Long? {
        val m = timeAmountPattern.matcher(string.lowercase().trim())
        if (!m.matches()) return null
        val hours = m.groupOrNull("h")?.toLongOrNull() ?: 0L
        val minutes = m.groupOrNull("m")?.toLongOrNull()
        val seconds = m.groupOrNull("s")?.toLongOrNull()
        val larger = hours * 3_600_000

        if (minutes == null && seconds == null) {
            return if (larger == 0L) null else now() + larger
        }

        val tabEnd = now() + (minutes ?: 0) * 60_000 + (seconds ?: 0) * 1_000
        return if (shouldSetCooldown(tabEnd, currentEnd, seconds != null)) {
            // таб округляет минуты вниз — считаем, что он только что обновился
            if (seconds == null) tabEnd + 60_000 + larger else tabEnd + larger
        } else {
            currentEnd
        }
    }

    private fun shouldSetCooldown(tabEnd: Long, currentEnd: Long, hasSeconds: Boolean): Boolean = when {
        tabEnd > currentEnd + 6_000 -> true
        !hasSeconds && tabEnd + 60_000 < currentEnd -> true
        hasSeconds && tabEnd + 1_000 < currentEnd -> true
        else -> false
    }
}
