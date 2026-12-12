package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.Keys
import dev.ice.data.SkyBlockData
import dev.ice.utils.KeyUtils

/**
 * Перенос at.hannibal2.skyhanni.features.garden.GardenWarpCommands.
 * Горячие клавиши: телепорт на спавн сада (/warp garden), установить спавн (/setspawn), барн (/plottp barn).
 * Работают ТОЛЬКО в саду; вне сада клавиши ничего не делают. Команды /home, /barn, /tp не переносились.
 */
object GardenWarps {
    private val config get() = Config.farming.warps

    private val wasHeld = mutableMapOf<Int, Boolean>()

    fun onTick() {
        val inGarden = SkyBlockData.inGarden && mc.gui.screen() == null
        handleKey(config.homeHotkey, inGarden) { send("warp garden") }
        handleKey(config.sethomeHotkey, inGarden) { send("setspawn") }
        handleKey(config.barnHotkey, inGarden) { send("plottp barn") }
    }

    /** Срабатывает на нажатие (фронт), а не пока клавиша зажата. */
    private fun handleKey(code: Int, allowed: Boolean, action: () -> Unit) {
        if (code == Keys.NONE) return
        val held = KeyUtils.isKeyHeld(code)
        val before = wasHeld.put(code, held) ?: false
        if (held && !before && allowed) action()
    }

    private fun send(command: String) {
        mc.player?.connection?.sendCommand(command)
    }
}
