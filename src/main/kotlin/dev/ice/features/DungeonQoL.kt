package dev.ice.features

import dev.ice.config.Config
import dev.ice.data.SkyBlockData

/**
 * Dungeons -> Dungeon QoL (in the Catacombs only):
 *  - Rare drop hider: "RARE DROP! Wither Essence (+195✯ Magic Find)" and the like aren't shown, nor heard (the
 *    ding / orb / level-up sounds in the half second after a hidden one);
 *  - Blessing message hider: "DUNGEON BUFF! qt5n found a Blessing of Power III!" and its "Granted you ..." lines;
 *  - Terminal message hider: "qt5n activated a terminal! (3/7)" / "completed a device!" / "activated a lever!" in chat
 *    and Hypixel's title / subtitle on screen (Dungeon Titles still reads them); instead a title of our own when a
 *    section is done ("(7/7)"), text and color set by the user;
 *  - Hide boss messages: the bosses' "[BOSS] ..." lines aren't shown (the mod still reads them);
 *  - Mute essence sound: the essence pickup sound (the experience orb sound, so custom sounds using it go too).
 */
object DungeonQoL : Listener {
    private val config get() = Config.data.dungeons

    /** Experience orb pickup: what essence plays. */
    private const val ESSENCE_SOUND = "entity.experience_orb.pickup"

    private fun inDungeon() = SkyBlockData.stableIsland.equals("Catacombs", ignoreCase = true)

    /** Sounds a rare drop comes with (muted for a moment after a hidden one). */
    private val dropSounds = setOf(
        "block.note_block.pling", "block.note_block.bell", "block.note_block.chime", "block.note_block.harp",
        "entity.experience_orb.pickup", "entity.player.levelup",
    )
    private var hiddenDropAt = 0L

    /** "qt5n activated a terminal! (3/7)", "completed a device! (5/7)", "activated a lever! (2/8)" (a rank in front is fine). */
    private val terminalStage = Regex("(?:activated a terminal|completed a device|activated a lever)! \\(\\d+/\\d+\\)\\s*$")

    private fun isTerminalMessage(text: String) =
        (text.contains("activated a") || text.contains("completed a device")) && terminalStage.containsMatchIn(text)

    private val stageCount = Regex("\\((\\d+)/(\\d+)\\)\\s*$")
    private val colorCodes = Regex("&([0-9a-fk-or])")

    override fun onChat(message: String) {
        if (!config.hideTerminalMessages) return
        val text = message.trim()
        if (!isTerminalMessage(text) || !inDungeon()) return
        val m = stageCount.find(text) ?: return
        if (m.groupValues[1] != m.groupValues[2]) return
        val alert = config.sectionDoneText.ifBlank { dev.ice.config.DungeonsConfig.DEFAULT_SECTION_DONE }
        dev.ice.render.TitleOverlay.show(alert.replace(colorCodes, "§$1"), 1_500)
        dev.ice.utils.Sounds.playWarning(dev.ice.utils.Sounds.Alert.SECTION_DONE)
    }

    /** Hypixel's title / subtitle on screen (raw text, may have color codes). */
    @JvmStatic
    fun shouldHideTitle(raw: String): Boolean {
        if (!config.hideTerminalMessages || !inDungeon()) return false
        return isTerminalMessage(SkyBlockData.stripColor(raw).trim())
    }

    fun shouldHide(clean: String): Boolean {
        if (!config.hideRareDrops && !config.hideBossMessages && !config.hideBlessings && !config.hideTerminalMessages) return false
        if (!inDungeon()) return false
        val text = clean.trimStart()
        if (config.hideTerminalMessages && isTerminalMessage(text.trimEnd())) return true
        if (config.hideRareDrops && text.startsWith("RARE DROP! ")) {
            hiddenDropAt = System.currentTimeMillis()
            return true
        }
        if (config.hideBossMessages && text.startsWith("[BOSS] ")) return true
        return config.hideBlessings && (
            text.startsWith("DUNGEON BUFF!") || text.startsWith("Granted you ") || text.startsWith("Also granted you ") ||
                (text.startsWith("A Blessing of ") && text.endsWith(" was picked up!"))
            )
    }

    @JvmStatic
    fun shouldMuteSound(path: String): Boolean {
        if (!inDungeon()) return false
        if (config.muteEssenceSound && path == ESSENCE_SOUND) return true
        return config.hideRareDrops && path in dropSounds && System.currentTimeMillis() - hiddenDropAt < 500
    }
}
