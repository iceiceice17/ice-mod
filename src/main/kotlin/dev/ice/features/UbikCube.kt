package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.Position
import dev.ice.config.UbikCubeConfig
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.ItemIcons
import dev.ice.utils.Sounds
import dev.ice.utils.formatDuration
import dev.ice.utils.now
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen

/**
 * Misc -> Ubik's Cube (port of Wallahi's): time until Split or Steal can be played again in the Rift
 * (2 hours after opening the menu, or the time from the "You need to wait" message), saved per profile.
 */
object UbikCube : HudFeature {
    override val label = "Ubik's Cube"
    private const val COOLDOWN = 7_200_000L
    private val cooldownPattern = Regex(".*SPLIT! You need to wait (.+) before you can play again\\..*")
    private val timePart = Regex("(\\d+)\\s*([hms])")
    /** Not cached here: the NEU skull icon arrives a bit later than the first frame (NeuItems caches it). */
    private val icon get() = ItemIcons.forItem("Ubik's Cube", "UBIKS_CUBE")
    private var lastSecond = 0L

    private val config get() = Config.misc.ubik
    override val position: Position get() = config.position
    override val defaultPosition: Position get() = UbikCubeConfig.DEFAULT_POSITION

    private fun end(): Long = Config.misc.ubikEnd[PestTracker.profileId] ?: 0L

    private fun setEnd(end: Long) {
        Config.misc.ubikEnd[PestTracker.profileId] = end
        Config.misc.ubikAlerted[PestTracker.profileId] = false
        Config.save()
    }

    override fun isEnabled() = config.enabled && SkyBlockData.currentIsland != null
    override fun shownInEditor() = config.enabled

    override fun lines(): List<HudLine> {
        if (!isEnabled()) return emptyList()
        val end = end()
        val left = end - now()
        if (end != 0L && left > 0) {
            if (config.onlyWhenReady) return emptyList()
            return listOf(HudLine("§e" + formatDuration(left), icon))
        }
        return listOf(HudLine("§aReady!", icon))
    }

    override fun previewLines() = listOf(HudLine("§e1h 23m", icon))

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (!config.enabled || screen !is AbstractContainerScreen<*>) return@register
            if (SkyBlockData.stripColor(screen.title.string).trim() == "Split or Steal") setEnd(now() + COOLDOWN)
        }
    }

    override fun onChat(message: String) {
        if (!config.enabled) return
        val m = cooldownPattern.matchEntire(message) ?: return
        parseDuration(m.groupValues[1])?.let { setEnd(now() + it) }
    }

    private fun parseDuration(text: String): Long? {
        var total = 0L
        var found = false
        for (part in timePart.findAll(text.lowercase())) {
            found = true
            val value = part.groupValues[1].toLong()
            total += when (part.groupValues[2]) {
                "h" -> value * 3_600_000
                "m" -> value * 60_000
                else -> value * 1000
            }
        }
        return if (found) total else null
    }

    override fun onTick(ticks: Int) {
        if (!config.enabled || !config.alert) return
        val second = now() / 1000
        if (second == lastSecond) return
        lastSecond = second
        val end = end()
        if (end == 0L || end > now()) return
        if (Config.misc.ubikAlerted[PestTracker.profileId] == true) return
        if (SkyBlockData.currentIsland == null) return
        Config.misc.ubikAlerted[PestTracker.profileId] = true
        Config.save()
        Chat.send("§aUbik's Cube is ready in the Rift!")
        TitleOverlay.show("§a§lUbik's Cube Ready!", 2000L)
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.UBIK)
    }
}
