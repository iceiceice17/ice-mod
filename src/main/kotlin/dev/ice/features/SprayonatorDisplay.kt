package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.SprayEntry
import dev.ice.config.SprayonatorConfig
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import dev.ice.utils.formatDuration
import dev.ice.utils.matchMatcher
import dev.ice.utils.now
import java.util.regex.Pattern

/**
 * Sprayonator Cooldown: how long the spray on each plot still lasts.
 * A spray lasts as long as the Sprayonator used says ("This effect lasts 30m!" in its lore): Sprayonator 30 min,
 * Juicy Sprayonator 45 min, Salty Sprayonator 60 min (SkyHanni SprayonatorType). The held Sprayonator is
 * remembered for a few seconds (the chat message can come after a slot change). The timer starts on
 * "SPRAYONATOR! You sprayed Plot - X with Y!" and is saved per profile, so it survives relogs.
 */
object SprayonatorDisplay : HudFeature {
    private val config: SprayonatorConfig get() = Config.farming.sprayonator

    private const val DEFAULT_DURATION = 30 * 60 * 1000L

    /** SkyHanni SprayonatorType: id -> duration. */
    private val durations = mapOf(
        "SPRAYONATOR" to 30 * 60_000L,
        "JUICY_SPRAYONATOR" to 45 * 60_000L,
        "SALTY_SPRAYONATOR" to 60 * 60_000L,
    )
    private val lastsPattern = Regex("This effect lasts (\\d+)m", RegexOption.IGNORE_CASE)

    /** Duration of the Sprayonator held last and when it was held. */
    private var heldDuration = DEFAULT_DURATION
    private var heldAt = 0L

    private fun checkHeld() {
        val stack = dev.ice.Ice.mc.player?.mainHandItem ?: return
        val id = SkyBlockData.skyBlockId(stack) ?: return
        val byId = durations[id] ?: return
        // The lore says it directly; the id is the fallback
        val lore = stack.get(net.minecraft.core.component.DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string) }.orEmpty()
        heldDuration = lore.firstNotNullOfOrNull { lastsPattern.find(it)?.groupValues?.get(1)?.toLongOrNull() }?.let { it * 60_000L } ?: byId
        heldAt = now()
    }

    override val label = "Sprayonator Cooldown"
    override val position get() = config.position
    override val defaultPosition get() = SprayonatorConfig.DEFAULT_POSITION

    private val sprayPattern =
        Pattern.compile("^SPRAYONATOR! You sprayed Plot - (?<plot>.+) with (?:\\d+ )?(?<spray>.+)!$")

    private fun sprays(): MutableMap<String, SprayEntry> =
        Config.garden.sprays.getOrPut(PestTracker.profileId) { mutableMapOf() }

    override fun isEnabled() = SkyBlockData.inOwnGarden && config.enabled

    override fun shownInEditor() = isEnabled()

    override fun lines(): List<HudLine> {
        if (!isEnabled()) return emptyList()
        val time = now()
        val active = sprays().filter { it.value.expiresAt > time }
        val current = PestTracker.currentPlot()?.name

        val shown = if (config.showAllPlots) active else active.filterKeys { it == current }
        if (shown.isEmpty()) {
            // Not in the Barn (it can't be sprayed)
            val inBarn = PestTracker.currentPlot()?.isBarn == true
            return if (current != null && !inBarn && !config.hideWhenNotSprayed) {
                listOf(HudLine("§aSprayonator: §cnot sprayed §7(Plot $current)"))
            } else emptyList()
        }

        val lines = mutableListOf(HudLine("§a§lSprayonator Cooldown"))
        // Current plot first, then by time left
        val sorted = shown.entries.sortedWith(compareBy({ it.key != current }, { it.value.expiresAt }))
        for ((plot, entry) in sorted) {
            val left = entry.expiresAt - time
            val color = if (left < 5 * 60 * 1000L) "§c" else "§e"
            val marker = if (plot == current) "§b▶ " else "§7"
            lines += HudLine("${marker}Plot $plot §7(${entry.material}): $color${formatDuration(left)}")
        }
        return lines
    }

    override fun previewLines() = listOf(
        HudLine("§a§lSprayonator Cooldown"),
        HudLine("§b▶ Plot 5 §7(Plant Matter): §e24m 31s"),
        HudLine("§7Plot 9 §7(Compost): §c3m 12s"),
    )

    override fun onChat(message: String) {
        sprayPattern.matchMatcher(message) {
            checkHeld()
            val duration = if (now() - heldAt < 10_000) heldDuration else DEFAULT_DURATION
            sprays()[group("plot").trim()] = SprayEntry(group("spray").trim(), now() + duration)
            Config.save()
        }
    }

    private var lastSecond = 0L

    override fun onTick(ticks: Int) {
        if (config.enabled && ticks % 5 == 0 && SkyBlockData.inOwnGarden) checkHeld()
        if (!config.enabled || !config.expireAlert) return
        val second = now() / 1000
        if (second == lastSecond) return
        lastSecond = second

        val time = now()
        var changed = false
        for ((plot, entry) in sprays()) {
            if (entry.alerted || entry.expiresAt > time) continue
            entry.alerted = true
            changed = true
            // Only alert for sprays that just ran out (not ones that expired while offline)
            if (time - entry.expiresAt > 10_000) continue
            TitleOverlay.show("§cSpray expired on §bPlot $plot§c!", 2_000)
            Chat.send("§cThe spray (${entry.material}) on §bPlot $plot §chas expired!")
            Sounds.playWarning(dev.ice.utils.Sounds.Alert.SPRAY)
        }
        if (changed) Config.save()
    }
}
