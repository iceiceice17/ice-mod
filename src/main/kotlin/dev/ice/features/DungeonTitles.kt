package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.DungeonTitlesConfig
import dev.ice.data.SkyBlockData

/**
 * Dungeons -> Dungeon Titles: a HUD (in the Catacombs) with up to 3 rows, the empty ones skipped:
 *  1. terminals stage (like NoammAddons F7Titles): the subtitle (or chat) "qt5n activated a terminal! (3/7)"
 *     (terminals, devices, levers) -> "Terminals 3/7";
 *     gone when the stage is done or the core opens;
 *  2. pos messages: a party member's "at core", "At SS" -> "Archer: at core" (their class from the tab list; a message
 *     that names the class itself, "ARCHER AT CORE", is shown as it is) for 4 s;
 *  3. melody (3 stages): a party member's "Melody 2/3" / "melody terminal is at 50%" / "melody" -> "Melody Archer 2/3",
 *     gone 6 s after the last update or when that player completes a terminal.
 * Which rows are shown is chosen in the settings.
 */
object DungeonTitles : HudFeature {
    private val config get() = Config.data.dungeons.titles

    override val label = "Dungeon Titles"
    override val position get() = config.position
    override val defaultPosition get() = DungeonTitlesConfig.DEFAULT_POSITION

    // "qt5n activated a terminal! (1/7)" (a rank or other text in front is fine)
    private val stage = Regex("(?<player>[A-Za-z0-9_]{1,16}) (?:activated a terminal|completed a device|activated a lever)! \\((?<n>\\d+)/(?<of>\\d+)\\)\\s*$")
    private val partyLine = Regex("^\\p{L}+ > (?:\\[[^]]+] )?(?<player>[A-Za-z0-9_]{1,16}): (?<msg>.+)$")
    private val posMessage = Regex("(?i)^(?:[a-z]+ )?at [a-z0-9]+(?: [a-z0-9]+)?!?$")
    private val melodyWord = Regex("(?i)\\bmelody\\b")
    private val melodyStage = Regex("\\b([0-3])\\s*/\\s*3\\b")
    private val melodyPercent = Regex("(\\d{1,3})\\s*%")
    /** Class colors: Archer red, Berserk orange, Healer purple, Tank green, Mage aqua. */
    private val classColors = mapOf("Archer" to "§c", "Berserk" to "§6", "Healer" to "§5", "Tank" to "§a", "Mage" to "§b")

    private fun colored(cls: String) = (classColors[cls] ?: "§f") + cls

    /** Melody progress in [msg] as stages of 3 ("2/3", or "66%" -> 2/3), null = none. */
    private fun melodyOf(msg: String): Int? {
        melodyStage.find(msg)?.let { return it.groupValues[1].toInt() }
        melodyPercent.find(msg)?.let { return Math.round(it.groupValues[1].toInt().coerceIn(0, 100) * 3 / 100.0).toInt() }
        return null
    }
    /** Dungeon tab list: "[300] [MVP+] qt5n ♲ (Archer L)" -> name, class. */
    private val tabClass = Regex("^\\[\\d+]\\s+(?:\\[[^]]+]\\s+)?(?<name>[A-Za-z0-9_]{1,16}).*\\((?<cls>Archer|Berserk|Healer|Mage|Tank)\\b")
    private val classes = listOf("Archer", "Berserk", "Healer", "Mage", "Tank")

    /** [player]'s dungeon class from the tab list, or the name itself. */
    private fun classOf(player: String): String = dungeonClass(player) ?: player

    /** [player]'s dungeon class from the tab list ("Archer", "Mage", ...), or null. Also used by Custom Leap Message. */
    fun dungeonClass(player: String): String? {
        for (line in SkyBlockData.tabLines) {
            val m = tabClass.find(SkyBlockData.stripColor(line).trim()) ?: continue
            if (m.groups["name"]!!.value.equals(player, ignoreCase = true)) return m.groups["cls"]!!.value
        }
        return null
    }

    private var terminals: String? = null
    private var terminalsAt = 0L
    private var pos: String? = null
    private var posAt = 0L
    private var melodyPlayer: String? = null
    private var melody: String? = null
    private var melodyAt = 0L
    private var melodyStageNow = 0

    private fun inDungeon() = SkyBlockData.stableIsland.equals("Catacombs", ignoreCase = true)

    override fun isEnabled() = config.enabled

    override fun shownInEditor() = isEnabled() && inDungeon()

    /** F7 subtitles (MixinClientPacketListener, game thread). */
    @JvmStatic
    fun onSubtitle(raw: String) {
        if (!config.enabled) return
        val text = SkyBlockData.stripColor(raw).trim()
        if (text.isEmpty()) return
        stageFrom(text, System.currentTimeMillis())
    }

    /** Terminal / device / lever progress in [text]; true = it was one. */
    private fun stageFrom(text: String, now: Long): Boolean {
        val m = stage.find(text) ?: return false
        val n = m.groups["n"]!!.value.toInt()
        val of = m.groups["of"]!!.value.toInt()
        terminals = "§6Terminals " + (if (n >= of) "§a" else "§c") + "$n§7/§a$of"
        // A done stage stays a moment
        terminalsAt = if (n >= of) now - 57_000 else now
        if (m.groups["player"]!!.value.equals(melodyPlayer, ignoreCase = true)) melody = null
        return true
    }

    override fun onChat(message: String) {
        if (!config.enabled) return
        val text = message.trim()
        val now = System.currentTimeMillis()
        if (stageFrom(text, now)) return
        if (text == "The Core entrance is opening!") {
            terminals = null
            return
        }
        val p = partyLine.matchEntire(text) ?: return
        val player = p.groups["player"]!!.value
        val msg = p.groups["msg"]!!.value.trim()
        // "Melody 1/3", "melody terminal is at 66%", or just "2/3" / "66%" from the one doing melody
        val progress = melodyOf(msg)
        // Like NoammAddons MelodyDisplay: during terminals any party message with "x/3" or "33%" (not ending with ")")
        val duringTerminals = terminals != null && now - terminalsAt < 60_000
        val melodyLike = melodyWord.containsMatchIn(msg) ||
            (progress != null && !msg.endsWith(")") && (duringTerminals || player.equals(melodyPlayer, ignoreCase = true)))
        if (melodyLike) {
            melodyPlayer = player
            melodyStageNow = progress ?: if (melody == null) 0 else melodyStageNow
            melody = "§dMelody " + colored(classOf(player)) + " §f$melodyStageNow§7/§f3"
            melodyAt = now
            return
        }
        if (msg.length <= 32 && posMessage.matches(msg)) {
            // "ARCHER AT CORE" already says who: in that class's color
            val named = classes.firstOrNull { msg.startsWith(it, ignoreCase = true) }
            pos = if (named != null) (classColors[named] ?: "§f") + msg else colored(classOf(player)) + "§7: §f$msg"
            posAt = now
        }
    }

    override fun lines(): List<HudLine> {
        if (!config.enabled || !inDungeon()) return emptyList()
        val now = System.currentTimeMillis()
        if (terminals != null && now - terminalsAt > 60_000) terminals = null
        if (pos != null && now - posAt > 4_000) pos = null
        if (melody != null && now - melodyAt > 6_000) melody = null
        return buildList {
            if (config.terminals) terminals?.let { add(HudLine(it)) }
            if (config.posMessages) pos?.let { add(HudLine(it)) }
            if (config.melody) melody?.let { add(HudLine(it)) }
        }
    }

    override fun previewLines() = buildList {
        if (config.terminals) add(HudLine("§6Terminals §f1§7/§f7"))
        if (config.posMessages) add(HudLine("§cArcher§7: §fat core"))
        if (config.melody) add(HudLine("§dMelody §bMage §f2§7/§f3"))
    }

    override fun onWorldChange() {
        terminals = null
        pos = null
        melody = null
        melodyPlayer = null
    }
}
