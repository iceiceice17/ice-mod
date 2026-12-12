package dev.ice.features

import dev.ice.config.Config
import dev.ice.data.SkyBlockData

/**
 * "Hide Rain" in the Garden and Fishing QoL -> Hide Weather on Backwater Bayou / Lotus Atoll:
 * used by MixinLevel.getRainLevel / getThunderLevel (client world only, visual only).
 */
object GardenRain : Listener {
    private val weatherIslands = setOf("backwater bayou", "lotus atoll")

    /** Worked out with the tab list updates: getRainLevel is asked many times a frame (and off the game thread). */
    @Volatile
    private var hide = false

    override fun onDataUpdate() {
        hide = try {
            (Config.farming.hideGardenRain && SkyBlockData.inGarden) ||
                (Config.data.fishing.hideWeather && SkyBlockData.currentIsland?.lowercase() in weatherIslands)
        } catch (_: Throwable) {
            false
        }
    }

    override fun onWorldChange() {
        hide = false
    }

    @JvmStatic
    fun shouldHide(): Boolean = hide
}
