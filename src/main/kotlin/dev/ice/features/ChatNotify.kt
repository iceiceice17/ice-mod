package dev.ice.features

import dev.ice.config.ChatNotifyEntry
import dev.ice.config.Config
import dev.ice.data.Islands
import dev.ice.render.TitleOverlay
import dev.ice.utils.Sounds
import dev.ice.utils.now

/** Custom Chat Notify tab (port of Wallahi's Chat Notify): a title and / or a sound when a chat message contains a text. */
object ChatNotify : Listener {
    private const val COOLDOWN_MS = 500L
    private var lastAt = 0L
    private var lastIndex = -1

    private val config get() = Config.misc.chatNotify

    override fun onChat(message: String) {
        // No on/off switch: each rule has its own (Custom Chat Notify tab)
        if (config.entries.isEmpty()) return
        val line = dev.ice.data.SkyBlockData.stripColor(message).trim()
        if (line.isEmpty()) return
        for ((index, entry) in config.entries.withIndex()) {
            val needle = entry.message.trim()
            if (!entry.enabled || needle.isEmpty() || !line.contains(needle, ignoreCase = true) || !Islands.matches(entry.islands)) continue
            fire(index, entry, line)
            return
        }
    }

    private fun fire(index: Int, entry: ChatNotifyEntry, line: String) {
        val time = now()
        if (index == lastIndex && time - lastAt < COOLDOWN_MS) return
        lastIndex = index
        lastAt = time
        val text = entry.notification.trim().ifEmpty { line }.replace('&', '§')
        if (entry.notify) TitleOverlay.show(text, 1800L, argb = entry.color.current())
        if (entry.sound) Sounds.play(entry.soundId)
    }
}
