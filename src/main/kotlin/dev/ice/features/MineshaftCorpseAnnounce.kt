package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.PartyTracker
import dev.ice.data.SkyBlockData
import dev.ice.utils.Chat
import java.util.regex.Pattern

/**
 * Mineshaft Announce: on entering a Glacite Mineshaft, one party chat message with (each part optional, in this order)
 *   1. party transfer request "!pt <your name>",
 *   2. mineshaft name (SkyHanni MineshaftDetection: the scoreboard line with the type code, TOPA_1 -> "Topaz 1"),
 *   3. corpses and their types.
 *
 * Corpses come from the "Frozen Corpses:" tab widget (SkyHanni CorpseFinder.tabWidgetCorpsePattern).
 * Armor stands with a corpse helmet (SkyHanni CorpseFinder / CorpseType) are only used to know when all corpses
 * were found, for "Mute Organ Donor" (SkyHanni MuteOrganDonor).
 */
object MineshaftCorpseAnnounce {
    private val config get() = Config.mining.corpseAnnounce

    /** " Lapis: NOT LOOTED" / " Umber: LOOTED" */
    private val corpsePattern = Pattern.compile("\\s*(?<corpse>\\w+): (?:NOT )?LOOTED\\s*")

    private const val WIDGET_NAME = "Frozen Corpses"
    private const val WIDGET_TIMEOUT_MS = 15_000L
    /** Without a known name after this long, the message is sent without it. */
    private const val NAME_TIMEOUT_MS = 5_000L

    /** Order of the types like SkyHanni CorpseType. */
    private val typeOrder = listOf("Lapis", "Tungsten", "Umber", "Vanguard")

    /** SkyHanni MineshaftDetection.MineshaftType: scoreboard code -> name. */
    private val mineshaftNames = linkedMapOf(
        "TOPA_1" to "Topaz 1", "TOPA_2" to "Topaz 2", "SAPP_1" to "Sapphire 1", "SAPP_2" to "Sapphire 2",
        "AMET_1" to "Amethyst 1", "AMET_2" to "Amethyst 2", "AMBE_1" to "Amber 1", "AMBE_2" to "Amber 2",
        "JADE_1" to "Jade 1", "JADE_2" to "Jade 2", "TITA_1" to "Titanium", "UMBE_1" to "Umber",
        "TUNG_1" to "Tungsten", "FAIR_1" to "Vanguard", "RUBY_1" to "Ruby 1", "RUBY_2" to "Ruby 2",
        "RUBY_C" to "Ruby Crystal", "ONYX_1" to "Onyx 1", "ONYX_2" to "Onyx 2", "ONYX_C" to "Onyx Crystal",
        "AQUA_1" to "Aquamarine 1", "AQUA_2" to "Aquamarine 2", "AQUA_C" to "Aquamarine Crystal",
        "CITR_1" to "Citrine 1", "CITR_2" to "Citrine 2", "CITR_C" to "Citrine Crystal",
        "PERI_1" to "Peridot 1", "PERI_2" to "Peridot 2", "PERI_C" to "Peridot Crystal",
        "JASP_1" to "Jasper", "JASP_C" to "Jasper Crystal", "OPAL_1" to "Opal", "OPAL_C" to "Opal Crystal",
        "LITT_L" to "Littlefoot's Den",
    )

    /** Corpse armor stand helmet (SkyBlock id) -> type (SkyHanni CorpseType). */
    private val helmets = mapOf(
        "LAPIS_ARMOR_HELMET" to "Lapis", "MINERAL_HELMET" to "Tungsten",
        "ARMOR_OF_YOG_HELMET" to "Umber", "VANGUARD_HELMET" to "Vanguard",
    )

    private var announced = false
    private var enteredAt = 0L
    private var warnedMissingWidget = false

    private val seenCorpses = HashMap<Int, String>()
    private var lastReading: List<String>? = null
    private var stableReads = 0
    /** Corpses ready to be announced (null = not known yet). */
    private var corpses: List<String>? = null
    private var mineshaftName: String? = null
    /** Total corpses in the tab widget (for "all found"). */
    private var widgetTotal = -1

    /** All corpses of this mineshaft were found (seen as armor stands): Organ Donor pings are just noise now. */
    val allCorpsesFound get() = widgetTotal > 0 && seenCorpses.size >= widgetTotal

    fun onWorldChange() {
        announced = false
        enteredAt = 0L
        warnedMissingWidget = false
        seenCorpses.clear()
        lastReading = null
        stableReads = 0
        corpses = null
        mineshaftName = null
        widgetTotal = -1
    }

    fun inMineshaft(): Boolean {
        val area = SkyBlockData.widget("Area")?.firstOrNull()
        if (area != null) return area.contains("Mineshaft")
        return SkyBlockData.scoreboardLines.any { it.contains("Glacite Mineshafts") }
    }

    private fun needsScan() = (config.enabled && !announced) || Config.mining.qol.muteOrganDonor

    /** Every tick: corpse armor stands. */
    private var tickCounter = 0

    fun onTick() {
        // The armor stands are only needed for Mute Organ Donor (the announce counts corpses from the tab)
        if (!Config.mining.qol.muteOrganDonor || ++tickCounter % 5 != 0 || !inMineshaft()) return
        val level = mc.level ?: return
        val now = System.currentTimeMillis()
        if (enteredAt == 0L) enteredAt = now
        for (entity in level.entitiesForRendering()) {
            if (entity !is net.minecraft.world.entity.decoration.ArmorStand) continue
            if (entity.id in seenCorpses) continue
            val helmet = runCatching { entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD) }.getOrNull() ?: continue
            val type = helmets[SkyBlockData.skyBlockId(helmet)] ?: continue
            seenCorpses[entity.id] = type
        }
        // The armor stands are only used for "all corpses found" (Mute Organ Donor), the count comes from the tab
        tryAnnounce()
    }

    /** Every 5 ticks after the tab / scoreboard were read. */
    fun onDataUpdate() {
        if (!needsScan() || !inMineshaft()) return
        if (enteredAt == 0L) enteredAt = System.currentTimeMillis()

        if (mineshaftName == null) {
            mineshaftName = SkyBlockData.scoreboardLines.firstNotNullOfOrNull { line ->
                mineshaftNames.entries.firstOrNull { line.contains(it.key) }?.value
            }
        }

        val widget = SkyBlockData.widget(WIDGET_NAME)
        if (widget == null) {
            if (config.enabled && config.showTypes && !warnedMissingWidget && System.currentTimeMillis() - enteredAt > WIDGET_TIMEOUT_MS) {
                warnedMissingWidget = true
                if (config.localMessage) Chat.error("Frozen Corpses widget not found in the tab list - enable it in /widget.")
            }
        } else {
            val reading = widget.mapNotNull { line -> corpsePattern.matcher(line).takeIf { it.matches() }?.group("corpse") }
            // One repeat (0.25 s) so a half-loaded widget isn't sent; "0 corpses" waits a bit longer
            if (reading == lastReading) stableReads++ else stableReads = 0
            lastReading = reading
            if (stableReads >= (if (reading.isEmpty()) 3 else 1)) {
                widgetTotal = reading.size
                if (corpses == null) corpses = reading
            }
        }
        tryAnnounce()
    }

    private fun tryAnnounce() {
        if (!config.enabled || announced || enteredAt == 0L) return
        val waited = System.currentTimeMillis() - enteredAt
        // Each enabled part must be known (the name gives up after a few seconds)
        if (needsCorpses() && corpses == null) return
        if (config.showName && mineshaftName == null && waited < NAME_TIMEOUT_MS) return
        announced = true
        announce()
    }

    /** Corpses are needed for "Show corpse types", or as the plain count when nothing else is on. */
    private fun needsCorpses() = config.showTypes || (!config.showName && !config.partyTransfer)

    private fun announce() {
        val text = buildMessage(mc.player?.name?.string, mineshaftName, corpses.orEmpty())
        if (text.isEmpty()) return
        // Your own chat copy never has the "!pt <name>" part
        if (config.localMessage) {
            buildMessage(null, mineshaftName, corpses.orEmpty()).takeIf { it.isNotEmpty() }?.let { Chat.send("§b$it") }
        }

        if (config.onlyInParty && !PartyTracker.isInParty()) return
        Meow.bySelf { mc.player?.connection?.sendCommand("pc $text") }
    }

    /** Parts in this order: "!pt <name>", mineshaft name, corpses (types). Only the enabled ones. */
    fun buildMessage(playerName: String?, name: String?, corpses: List<String>): String {
        val parts = mutableListOf<String>()
        if (config.partyTransfer && playerName != null) parts += "!pt $playerName"
        if (config.showName && name != null) parts += name
        if (needsCorpses()) parts += corpseText(corpses)
        return parts.joinToString(" | ")
    }

    private fun corpseText(corpses: List<String>): String {
        val total = corpses.size
        val word = if (total == 1) "corpse" else "corpses"
        if (total == 0 || !config.showTypes) return "$total $word"
        val counts = corpses.groupingBy { it }.eachCount()
        val sorted = counts.entries.sortedBy { typeOrder.indexOf(it.key).let { i -> if (i < 0) Int.MAX_VALUE else i } }
        return "$total $word (" + sorted.joinToString(", ") { "${it.value}x ${it.key}" } + ")"
    }

    /** Called from MixinSoundEngine: Organ Donor accessory pings (note block harp) once all corpses are found. */
    @JvmStatic
    fun shouldMuteSound(soundPath: String): Boolean =
        Config.mining.qol.muteOrganDonor && soundPath == "block.note_block.harp" && inMineshaft() && allCorpsesFound
}
