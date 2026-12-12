package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.mixin.ChatComponentAccessor

/**
 * Misc -> Chat -> Event message hider (like SkyHanni's "Event Level Up" filter). Hides the event level-up block:
 *   ▬▬▬ / ✦ LEVEL UP! ✦ / (empty) / You are now Event Level 84! / You earned 26 Event Silver! / ▬▬▬
 * Checked on the text without colors (the colors change from event to event). The ▬▬▬ line before "LEVEL UP!"
 * arrives first, so it is taken back out of the chat when "LEVEL UP!" comes.
 */
object EventMessageHider {
    private val separator = Regex("^▬{10,}$")
    /** "LEVEL UP!" between two obfuscated (§k) characters. */
    private val levelUp = Regex("^\\S?\\s*LEVEL UP!\\s*\\S?$")
    private val level = Regex("^You are now Event Level [\\d,]+!$")
    private val silver = Regex("^You earned [\\d,]+ Event Silver!$")

    private var openedAt = 0L
    private var lines = 0
    private fun open() = System.currentTimeMillis() - openedAt < 3_000 && lines < 8

    fun shouldHide(clean: String): Boolean {
        if (!Config.misc.hideEventMessages) return false
        // The whole block in one message
        if (clean.contains("Event Level") && clean.contains("LEVEL UP!")) return true
        val text = clean.trim()
        if (levelUp.matches(text)) {
            openedAt = System.currentTimeMillis()
            lines = 0
            removeSeparatorBefore()
            return true
        }
        if (level.matches(text) || silver.matches(text)) return true
        if (!open()) return false
        lines++
        if (separator.matches(text)) {
            openedAt = 0 // the closing line: the block is over
            return true
        }
        return text.isEmpty()
    }

    /** The ▬▬▬ line that opened the block is already in the chat: take it out. */
    private fun removeSeparatorBefore() {
        val chat = mc.gui.hud.chat
        val messages = (chat as ChatComponentAccessor).`ice$allMessages`()
        val last = messages.firstOrNull() ?: return
        if (!separator.matches(SkyBlockData.stripColor(last.content().string).trim())) return
        messages.removeAt(0)
        chat.rescaleChat()
    }
}
