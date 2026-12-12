package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.LeapPlayer
import dev.ice.data.SkyBlockData

/**
 * Dungeons -> Custom Leap Message: like Odin / NoammAddons "Leap announce" - on "You have teleported to <name>!"
 * a party chat message is sent right away (same tick as the chat message, no delay), with the player's own text
 * or the default one ({name} = the player, {class} = their dungeon class from the tab list). Players are matched by UUID (tab list), so a name change keeps the message.
 */
object LeapMessage : Listener {
    private val leaped = Regex("^You have teleported to (\\w{1,16})!$")

    private val config get() = Config.data.dungeons.leapMessage

    private fun inDungeon() = SkyBlockData.stableIsland.equals("Catacombs", ignoreCase = true)

    override fun onChat(message: String) {
        val cfg = config
        if (!cfg.enabled) return
        val name = leaped.matchEntire(SkyBlockData.stripColor(message).trim())?.groupValues?.get(1) ?: return
        if (!inDungeon()) return
        var text = messageFor(name).replace("{name}", name)
        if (text.contains("{class}")) text = text.replace("{class}", DungeonTitles.dungeonClass(name) ?: "?")
        text = text.trim()
        if (text.isEmpty()) return
        mc.player?.connection?.sendCommand("pc $text")
    }

    private fun messageFor(name: String): String {
        val cfg = config
        val uuid = runCatching { mc.player?.connection?.getPlayerInfo(name)?.profile?.id()?.toString()?.replace("-", "") }.getOrNull()
        val entry = cfg.players.firstOrNull { uuid != null && it.uuid.equals(uuid, ignoreCase = true) }
            ?: cfg.players.firstOrNull { it.name.equals(name, ignoreCase = true) }
        if (entry != null) {
            // Name changed / UUID not known yet: keep the entry up to date
            if (uuid != null && (entry.uuid != uuid || entry.name != name)) {
                entry.uuid = uuid
                entry.name = name
                Config.save()
            }
            if (entry.message.isNotBlank()) return entry.message
        }
        return cfg.defaultMessage
    }

    /** The UUID of [entry] from its name (tab list, else Mojang), filled in the background. */
    fun resolve(entry: LeapPlayer) {
        val name = entry.name.trim()
        if (name.isEmpty() || !name.matches(Regex("\\w{1,16}"))) {
            entry.uuid = ""
            return
        }
        BlockedPlayers.uuidOf(name) { uuid ->
            if (entry.name.trim().equals(name, ignoreCase = true)) {
                entry.uuid = uuid ?: ""
                Config.save()
            }
        }
    }
}
