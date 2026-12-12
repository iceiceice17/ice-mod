package dev.ice.features

import dev.ice.config.Config
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents

/**
 * Misc -> Meow: " meow" at the end of every chat message you send ("Hi all" -> "Hi all meow"), also in
 * /pc, /gc, /msg... Messages the mod sends by itself (Chat Commands answers, Mineshaft Announce) are left alone.
 */
object Meow {
    /** Chat channel commands and where their text starts (/msg <name> <text>: after the name). */
    private val channels = setOf("pc", "pchat", "gc", "gchat", "ac", "achat", "cc", "cchat", "oc", "ochat", "r", "reply")
    private val directMessages = setOf("msg", "w", "tell", "message", "whisper")

    /** Set while ICE sends its own messages. */
    @Volatile
    var automated = false

    private const val MAX_LENGTH = 256

    /** The word set in the settings ("meow" when empty). */
    private val word get() = Config.misc.meowWord.trim().ifEmpty { "meow" }

    /** Sends something on behalf of the mod without the meow. */
    inline fun <T> bySelf(block: () -> T): T {
        automated = true
        try {
            return block()
        } finally {
            automated = false
        }
    }

    private fun add(text: String): String {
        if (!Config.misc.meow || automated) return text
        val trimmed = text.trimEnd()
        val w = word
        if (trimmed.isEmpty() || trimmed.endsWith(w, ignoreCase = true)) return text
        if (trimmed.length + 1 + w.length > MAX_LENGTH) return text
        return "$trimmed $w"
    }

    fun register() {
        ClientSendMessageEvents.MODIFY_CHAT.register { message -> add(message) }
        ClientSendMessageEvents.MODIFY_COMMAND.register { command ->
            val parts = command.split(' ')
            val name = parts.firstOrNull()?.lowercase().orEmpty()
            when {
                name in channels && parts.size >= 2 -> add(command)
                name in directMessages && parts.size >= 3 -> add(command)
                else -> command
            }
        }
    }
}
