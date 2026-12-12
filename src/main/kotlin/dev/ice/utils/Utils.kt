package dev.ice.utils

import dev.ice.Ice.mc
import net.minecraft.network.chat.Component
import java.util.regex.Matcher
import java.util.regex.Pattern

fun now(): Long = System.currentTimeMillis()

/** Аналог TimeUtils.format из SkyHanni: "1h 5m", "1m 58s", "29m", "8s". */
fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return when {
        hours > 0 -> if (minutes > 0) "${hours}h ${minutes}m" else "${hours}h"
        minutes > 0 -> if (seconds > 0) "${minutes}m ${seconds}s" else "${minutes}m"
        else -> "${seconds}s"
    }
}

fun Long.addSeparators(): String = "%,d".format(this)
fun Double.addSeparators(): String = Math.round(this).addSeparators()

fun pluralize(amount: Int, word: String) = if (amount == 1) word else "${word}s"

/** Аналоги RegexUtils.matchMatcher / firstMatcher из SkyHanni. */
inline fun <T> Pattern.matchMatcher(text: String, block: Matcher.() -> T): T? =
    matcher(text).let { if (it.matches()) block(it) else null }

inline fun <T> Pattern.firstMatcher(lines: List<String>, block: Matcher.() -> T): T? {
    for (line in lines) {
        val m = matcher(line)
        if (m.matches()) return block(m)
    }
    return null
}

fun Matcher.groupOrNull(name: String): String? = try {
    group(name)
} catch (_: IllegalArgumentException) {
    null
}

object Chat {
    private const val PREFIX = "§f§lI§b§lC§3§lE §8» §r"

    fun send(message: String) {
        mc.gui.hud.chat.addClientSystemMessage(Component.literal(PREFIX + message))
    }

    fun error(message: String) = send("§c$message")

    /** A line without the ICE prefix. */
    fun raw(message: String) {
        mc.gui.hud.chat.addClientSystemMessage(Component.literal(message))
    }
}

