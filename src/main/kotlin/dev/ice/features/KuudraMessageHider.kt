package dev.ice.features

import dev.ice.config.Config
import dev.ice.data.SkyBlockData

/**
 * Kuudra -> Kuudra QoL -> Useless message hider (only in Kuudra): hides the chosen messages
 * (for now Elle's "[NPC] Elle: ..." lines). Hidden messages are still read by the mod first (Kuudra Profit runs).
 */
object KuudraMessageHider {
    fun shouldHide(clean: String): Boolean {
        val config = Config.data.kuudra
        if (!config.uselessMessageHider) return false
        // Right after joining the instance the tab list (island) isn't loaded yet: Elle talks only in Kuudra anyway
        val island = SkyBlockData.currentIsland
        if (island != null && !island.equals("Kuudra", ignoreCase = true)) return false
        return config.hideElle && clean.trimStart().startsWith("[NPC] Elle:")
    }
}
