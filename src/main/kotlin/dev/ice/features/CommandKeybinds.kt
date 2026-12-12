package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.CommandKeybind
import dev.ice.config.Config
import dev.ice.config.Keys
import dev.ice.data.Islands
import dev.ice.utils.KeyUtils
import java.util.IdentityHashMap

/**
 * Командные бинды: по нажатию клавиши выполняется команда (например, "gfs").
 *  - срабатывает один раз на нажатие (фронт), не повторяется при удержании;
 *  - не срабатывает при открытом экране (чат, инвентарь, меню);
 *  - работает только на выбранных островах (пустой список — на всех);
 *  - между командами минимум 250 мс, чтобы случайно не заспамить сервер.
 */
object CommandKeybinds {
    private const val MIN_DELAY_MS = 250L

    private val wasHeld = IdentityHashMap<CommandKeybind, Boolean>()
    private var lastSent = 0L

    fun onTick() {
        val entries = Config.commandKeybinds.entries
        wasHeld.keys.retainAll(entries.toSet())

        for (entry in entries) {
            if (entry.key == Keys.NONE) continue
            val held = KeyUtils.isKeyHeld(entry.key)
            val before = wasHeld.put(entry, held) ?: false
            if (!held || before) continue

            if (!entry.enabled || mc.gui.screen() != null) continue
            if (!Islands.matches(entry.islands)) continue
            val command = entry.command.trim().removePrefix("/").trim()
            if (command.isEmpty()) continue
            if (System.currentTimeMillis() - lastSent < MIN_DELAY_MS) continue

            lastSent = System.currentTimeMillis()
            mc.player?.connection?.sendCommand(command)
        }
    }
}
