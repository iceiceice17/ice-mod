package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.Position
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Sounds
import net.minecraft.world.entity.decoration.ArmorStand

/**
 * Slayers QoL:
 *  - Cocoon Warning (SkyHanni SlayerCocoonWarning + CocoonAPI): "YOU COCOONED YOUR SLAYER BOSS" and
 *    "CAUGHT! You cocooned a <slayer miniboss>!" -> your title text + sound (boss and miniboss separately);
 *  - Boss Spawn Alert (like Skyblocker's boss spawn alert): the "Slayer Quest" part of the scoreboard
 *    switches to "Slay the boss!" -> title + sound, only when the boss itself spawns.
 *  - Spawn time / Kill time (SkyHanni SlayerTimeMessages): "SLAYER QUEST STARTED!" -> boss spawn -> "NICE! SLAYER BOSS SLAIN!".
 * Fix Ghast Sounds lives in SlayerHighlight (it needs the slayer positions).
 */
object SlayerQoL : Listener {
    private val daggerTitle = Regex("\\b(?:ASHEN|SPIRIT|CRYSTAL|AURIC)\\b|ATTUNEMENT|DAGGER|HELLION SHIELD")

    /** Slayers QoL -> Hide daggers message: Hypixel's attunement title / subtitle on the Crimson Isle. */
    @JvmStatic
    fun shouldHideDaggerTitle(raw: String): Boolean {
        if (!Config.data.slayer.slayers.hideDaggerMessages) return false
        if (SkyBlockData.currentIsland != "Crimson Isle") return false
        val text = SkyBlockData.stripColor(raw).trim().uppercase()
        return text.isNotEmpty() && text.length <= 60 && daggerTitle.containsMatchIn(text)
    }

    private val slayers get() = Config.slayer.slayers

    private val bossCocoonPattern = Regex("COCOONED YOUR SLAYER BOSS")
    private val cocoonPattern = Regex("^CAUGHT! You cocooned an? (?<name>[\\w ]+)!$")
    private val colorCodes = Regex("&([0-9a-fk-or])")

    /** Scoreboard quest part: spawning (kills / XP progress), boss out, boss slain. */
    private enum class Phase { NONE, SPAWNING, BOSS, SLAIN, OTHER }

    /** Spawning progress: "(1,234/5,000) Combat XP", "(12/40) Kills". */
    private val progressPattern = Regex("\\(\\s*[\\d,.]+[kKmM]?\\s*/\\s*[\\d,.]+[kKmM]?\\s*\\)|Combat XP|Kills", RegexOption.IGNORE_CASE)
    private var phase = Phase.NONE

    /** Spawn / kill time (SkyHanni SlayerTimeMessages): quest start, boss spawn. 0 = unknown. */
    private var questStart = 0L
    private var bossSpawn = 0L

    /**
     * The scoreboard showed the spawning progress of the current quest. Only then is "Slay the boss!" a new boss:
     * right after a kill the scoreboard still says "Slay the boss!" for a moment, and fast spawns go by without
     * any other change, so phase changes alone aren't enough.
     */
    private var sawProgress = false

    /**
     * The boss was cocooned ("YOU COCOONED YOUR SLAYER BOSS"): it died at that moment (kill time); while the
     * cocoon is there the scoreboard flickers, nothing is a new boss until the next "SLAYER QUEST STARTED!".
     */
    private var cocooned = false

    /** "42.3s" / "1m 5.2s" */
    private fun preciseTime(ms: Long): String {
        val tenths = (ms / 100).coerceAtLeast(0)
        val minutes = tenths / 600
        val seconds = "${(tenths % 600) / 10}.${tenths % 10}s"
        return if (minutes > 0) "${minutes}m $seconds" else seconds
    }

    private fun now() = System.currentTimeMillis()

    private fun bossSpawned() {
        bossSpawn = now()
        sawProgress = false
        if (slayers.spawnTime && questStart != 0L) {
            dev.ice.utils.Chat.send("§eSlayer boss spawned in §b${preciseTime(bossSpawn - questStart)}")
        }
        if (slayers.spawnAlert) alert("&c&lBoss Spawned!", 1_500)
    }

    /** The boss died (cocoon, chat or scoreboard, whichever is first; the others are ignored). */
    private fun bossKilled() {
        val spawn = bossSpawn
        if (spawn == 0L) return
        if (slayers.killTime) dev.ice.utils.Chat.send("§eSlayer boss killed in §b${preciseTime(now() - spawn)}")
        bossSpawn = 0L
        sawProgress = false
        // With auto-slayer the next quest can start before the kill messages: keep that start
        if (questStart <= spawn) questStart = 0L
    }

    override fun onChat(message: String) {
        // "contains": Hypixel can send these with more lines in the same message
        val text = message.trim()
        when {
            text.contains("SLAYER QUEST STARTED!") -> {
                questStart = now()
                bossSpawn = 0L
                sawProgress = false
                cocooned = false
                return
            }
            text.contains("SLAYER QUEST FAILED!") -> { questStart = 0L; bossSpawn = 0L; sawProgress = false; return }
            text.contains("SLAYER QUEST COMPLETE!") || text.contains("SLAYER BOSS SLAIN!") -> { bossKilled(); return }
        }
        if (bossCocoonPattern.containsMatchIn(message)) {
            // The boss died into the cocoon: kill time up to now ("SLAYER QUEST COMPLETE!" can come later)
            bossKilled()
            cocooned = true
            if (slayers.cocoonBoss) alert(slayers.cocoonBossText)
            return
        }
        if (!slayers.cocoonMiniboss) return
        val name = cocoonPattern.matchEntire(message)?.groups?.get("name")?.value?.trim() ?: return
        val isMiniboss = SlayerHighlight.Slayer.entries.any { s -> s.miniBosses.any { it.equals(name, ignoreCase = true) } }
        if (isMiniboss) alert(slayers.cocoonMinibossText)
    }

    private fun timersEnabled() = slayers.spawnTime || slayers.killTime || slayers.spawnAlert

    override fun onTick(ticks: Int) {
        // Waiting for the boss: the scoreboard is read every tick, not every 5, so the spawn moment is exact
        // to 50 ms (spawn time and kill time both start from it)
        if (bossSpawn != 0L || cocooned || !timersEnabled() || ticks % 5 == 0) return
        if (questStart == 0L && phase != Phase.SPAWNING) return
        SkyBlockData.refreshScoreboard()
        updatePhase()
    }

    override fun onDataUpdate() = updatePhase()

    private fun updatePhase() {
        val lines = SkyBlockData.scoreboardLines
        val questIndex = lines.indexOfFirst { it.trim() == "Slayer Quest" }
        // "Slayer Quest" / boss name / "Slay the boss!" (or the kill / XP progress before that, "Boss slain!" after)
        val status = if (questIndex >= 0) lines.drop(questIndex + 2).take(2).joinToString(" ") else ""
        phase = when {
            questIndex < 0 -> Phase.NONE
            status.contains("Slay the boss", ignoreCase = true) -> Phase.BOSS
            status.contains("slain", ignoreCase = true) -> Phase.SLAIN
            progressPattern.containsMatchIn(status) -> Phase.SPAWNING
            // Lines missing / something else for a moment (flicker): nothing changes
            else -> Phase.OTHER
        }
        if (cocooned) return
        when (phase) {
            Phase.SPAWNING -> if (bossSpawn == 0L) {
                // "SLAYER QUEST STARTED!" missed (quest started before joining): from the first progress seen
                if (questStart == 0L) questStart = now()
                sawProgress = true
            }
            Phase.BOSS -> if (bossSpawn == 0L && sawProgress) bossSpawned()
            Phase.SLAIN -> bossKilled()
            Phase.NONE, Phase.OTHER -> {}
        }
    }

    private fun alert(text: String, duration: Long = 1_500) {
        TitleOverlay.show(text.replace(colorCodes, "§$1"), duration)
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.SLAYER)
    }

    override fun onWorldChange() {
        phase = Phase.NONE
    }
}

/**
 * Slayers QoL -> Maddox Hider: hides Maddox's slayer quest messages in chat. A hidden message is still read
 * by the mod first (Slayer Profit, spawn / kill time), like Hide Sack messages.
 */
object MaddoxHider {
    private val slayers get() = Config.slayer.slayers

    class Message(val key: String, val label: String, val pattern: Regex)

    val messages = listOf(
        Message("complete", "SLAYER QUEST COMPLETE!", Regex("^\\s*SLAYER QUEST COMPLETE!\\s*$")),
        Message("level", "<Slayer> Slayer LVL ... (level / XP left)", Regex("^\\s*(?:Zombie|Spider|Wolf|Enderman|Blaze|Vampire) Slayer LVL \\d+ - .*$")),
        Message("rng", "RNG Meter - ... Stored XP", Regex("^\\s*RNG Meter - [\\d,]+ Stored XP\\s*$")),
        Message("started", "SLAYER QUEST STARTED!", Regex("^\\s*SLAYER QUEST STARTED!\\s*$")),
        Message("goal", "» Slay ... worth of ...", Regex("^\\s*\\S?\\s*Slay .+ worth of .+$")),
        Message("slain", "NICE! SLAYER BOSS SLAIN!", Regex("^\\s*NICE! SLAYER BOSS SLAIN!\\s*$")),
        Message("maddox", "→ Talk to Maddox to claim your ... XP!", Regex("^\\s*\\S?\\s*Talk to Maddox.*$")),
    )

    fun isHidden(key: String) = slayers.maddoxHidden[key] ?: true

    /** Called with every chat message (colors removed): true = don't show it. */
    fun shouldHide(clean: String): Boolean {
        if (!slayers.maddoxHider) return false
        // One message can hold several lines: hidden when every line is one of the hidden ones
        val lines = clean.split('\n').filter { it.isNotBlank() }
        if (lines.isEmpty()) return false
        val now = System.currentTimeMillis()
        val hide = lines.all { line ->
            messages.any { m ->
                m.pattern.matches(line).also { if (it && m.key != "rng") lastSlayerMessage = now } &&
                    isHidden(m.key) &&
                    // "RNG Meter" also comes after dungeon runs: only the one right after a slayer message
                    (m.key != "rng" || now - lastSlayerMessage < 5_000)
            }
        }
        return hide
    }

    /** Last Maddox / slayer quest message (any of the list except RNG Meter), hidden or not. */
    private var lastSlayerMessage = 0L
}

/**
 * Fire Pillar (SkyHanni FirePillarDisplay), Inferno Demonlord on the Crimson Isle:
 * the pillar's nametag "2s 8 hits" -> HUD "Fire Pillar: 2s" + a title when a new pillar appears.
 */
object FirePillarDisplay : HudFeature {
    private val slayers get() = Config.slayer.slayers

    override val label = "Fire Pillar"
    override val position: Position get() = slayers.firePillarPosition
    override val defaultPosition get() = Position(5, 100)

    private val pillarPattern = Regex("^(?<seconds>\\d+)s 8 hits$")

    private var seconds: String? = null
    private var pillarId = -1

    override fun isEnabled() = slayers.firePillar && slayers.inferno.enabled

    private fun anyEnabled() = slayers.inferno.enabled && slayers.firePillar

    override fun shownInEditor() = isEnabled() && dev.ice.data.SkyBlockData.currentIsland == "Crimson Isle"

    override fun lines(): List<HudLine> {
        val s = seconds ?: return emptyList()
        if (!isEnabled()) return emptyList()
        return listOf(HudLine("§cFire Pillar: §b${s}s"))
    }

    override fun previewLines() = listOf(HudLine("§cFire Pillar: §b5s"))

    override fun onDataUpdate() {
        if (!anyEnabled() || SkyBlockData.currentIsland != "Crimson Isle") {
            seconds = null
            return
        }
        val player = mc.player ?: return
        val level = mc.level ?: return
        var found: Pair<ArmorStand, String>? = null
        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || !entity.hasCustomName()) continue
            if (entity.distanceTo(player) > 40f) continue
            val name = SkyBlockData.stripColor(entity.customName?.string.orEmpty()).trim()
            val m = pillarPattern.matchEntire(name) ?: continue
            found = entity to m.groups["seconds"]!!.value
            break
        }
        if (found == null) {
            seconds = null
            pillarId = -1
            return
        }
        val stand = found.first
        if (stand.id != pillarId) {
            pillarId = stand.id
            TitleOverlay.show("§c§lFire Pillar!", 1_500)
            Sounds.playWarning(dev.ice.utils.Sounds.Alert.SLAYER)
        }
        seconds = found.second
    }

    override fun onWorldChange() {
        seconds = null
        pillarId = -1
    }
}
