package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.VisitorHudConfig
import dev.ice.data.Garden
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.utils.formatDuration
import dev.ice.utils.now

/**
 * Farming -> Visitor -> Visitor HUD (port of Wallahi's Visitor List): the visitors waiting in the Garden from the
 * tab list "Visitors" widget, colored by rarity (NEW! = never served), and the time until the next one.
 * While farming the next visitor comes 3x faster: that time is shown too.
 */
object VisitorHud : HudFeature {
    private val config: VisitorHudConfig get() = Config.farming.visitorHud

    override val label = "Visitor HUD"
    override val position get() = config.position
    override val defaultPosition get() = VisitorHudConfig.DEFAULT_POSITION

    private const val BASE_VISITORS = 5
    private const val MAX_VISITORS = 10

    private val headerPattern = Regex("Visitors: \\((\\d+)(?:/(\\d+))?\\)")
    private val nextPattern = Regex("Next Visitor: (.+)")
    private val newMarker = Regex("\\s+NEW!$", RegexOption.IGNORE_CASE)
    private val timePattern = Regex("(?:(\\d+) ?h\\w* ?)?(?:(\\d+) ?m\\w* ?)?(?:(\\d+) ?s\\w* ?)?")

    private var widgetSeen = false
    private var count = 0
    private var names: List<String> = emptyList()
    private var newNames: Set<String> = emptySet()
    private var nextText: String? = null
    private var queueFull = false
    private var notUnlocked = false

    /** The tab shows the time in whole minutes / seconds and updates it now and then: counted down in between. */
    private var countdownText = ""
    private var countdownChangedAt = 0L

    override fun isEnabled() = SkyBlockData.inOwnGarden && config.enabled

    override fun shownInEditor() = config.enabled

    override fun onWorldChange() {
        widgetSeen = false
        count = 0
        names = emptyList()
        newNames = emptySet()
        nextText = null
        queueFull = false
        notUnlocked = false
        countdownText = ""
    }

    private fun capacity(): Int =
        (Config.garden.visitorCapacity[PestTracker.profileId] ?: BASE_VISITORS).coerceIn(BASE_VISITORS, MAX_VISITORS)

    private fun learnCapacity(seen: Int) {
        if (seen <= BASE_VISITORS) return
        val profile = PestTracker.profileId
        if (profile == "default") return
        if (seen > (Config.garden.visitorCapacity[profile] ?: BASE_VISITORS)) {
            Config.garden.visitorCapacity[profile] = seen.coerceAtMost(MAX_VISITORS)
            Config.save()
        }
    }

    override fun onDataUpdate() {
        if (!SkyBlockData.inOwnGarden || !config.enabled) return
        val lines = SkyBlockData.widget("Visitors")
        if (lines == null) {
            onWorldChange()
            return
        }
        widgetSeen = true
        var headerCount: Int? = null
        var next: String? = null
        val found = ArrayList<String>()
        val foundNew = LinkedHashSet<String>()
        for (line in lines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue
            val header = headerPattern.matchEntire(trimmed)
            if (header != null) {
                headerCount = header.groupValues[1].toIntOrNull() ?: 0
                header.groupValues[2].toIntOrNull()?.let { learnCapacity(it) }
                continue
            }
            val nextLine = nextPattern.matchEntire(trimmed)
            if (nextLine != null) {
                next = nextLine.groupValues[1].trim()
                continue
            }
            val expected = headerCount ?: continue
            if (found.size >= expected) continue
            val marker = newMarker.find(trimmed)
            val name = marker?.let { trimmed.substring(0, it.range.first).trim() }?.takeIf { it.isNotEmpty() } ?: trimmed
            found += name
            if (marker != null && name != trimmed) foundNew += name
        }
        count = headerCount ?: found.size
        learnCapacity(count)
        names = found
        newNames = foundNew
        nextText = next
        queueFull = next.equals("Queue Full!", ignoreCase = true)
        notUnlocked = next.equals("Not Unlocked!", ignoreCase = true)
    }

    private fun parseTime(text: String): Long? {
        val m = timePattern.matchEntire(text.trim().lowercase()) ?: return null
        if (m.value.isBlank()) return null
        val h = m.groupValues[1].toLongOrNull() ?: 0
        val min = m.groupValues[2].toLongOrNull() ?: 0
        val s = m.groupValues[3].toLongOrNull() ?: 0
        return ((h * 60 + min) * 60 + s) * 1000
    }

    /** Time left: the tab's value counted down since it last changed (Wallahi's TabCountdown). */
    private fun remaining(): Long? {
        val current = nextText?.trim()?.lowercase().orEmpty()
        if (current.isEmpty()) {
            countdownText = ""
            return null
        }
        val value = parseTime(current) ?: return null
        if (current != countdownText) {
            countdownText = current
            countdownChangedAt = now()
        }
        val since = now() - countdownChangedAt - 100
        return if (since in 500..60_000) (value - since).coerceAtLeast(0) else value
    }

    private fun farming() = now() - CropBreakMute.lastCropBreak < 2_000 && Garden.hasFarmingToolInHand()

    override fun lines(): List<HudLine> {
        if (!isEnabled()) return emptyList()
        if (!widgetSeen) return listOf(HudLine("§cVisitors widget not detected! §7(/widget)"))
        if (notUnlocked) return listOf(HudLine("§cVisitors not unlocked!"))
        val out = ArrayList<HudLine>()
        out += HudLine("§6§lVisitors §7($count/${capacity().coerceAtLeast(count)})")
        if (config.showNames) {
            for (name in names) out += HudLine(rarityColor(name) + name + if (name in newNames) " §eNEW!" else "")
        }
        if (config.showTimer) out += timerLine()
        return out
    }

    private fun timerLine(): HudLine {
        if (queueFull) return HudLine("§cQueue Full!")
        val left = remaining() ?: return HudLine("§bNext visitor: §cunknown")
        val text = "§bNext visitor: §e${formatDuration(left)}"
        if (!config.farmingEstimate || !farming()) return HudLine(text)
        return HudLine("$text §7(§a${formatDuration(left / 3)}§7 farming)")
    }

    override fun previewLines() = listOf(
        HudLine("§6§lVisitors §7(3/5)"),
        HudLine("§aBob"),
        HudLine("§6Madame Eleanor Q. Goldsworth III"),
        HudLine("§9Lazy Miner §eNEW!"),
        HudLine("§bNext visitor: §e11m §7(§a3m 40s§7 farming)"),
    )

    /** Visitor rarity colors (Wallahi's list). */
    private val colors: Map<String, String> by lazy {
        val rarity = mapOf(
            "uncommon" to "§a", "rare" to "§9", "legendary" to "§6", "mythic" to "§d", "special" to "§c",
        )
        RARITIES.trim().lines().mapNotNull { line ->
            val name = line.substringBefore('|').trim()
            val r = line.substringAfter('|', "").trim()
            if (name.isEmpty()) null else name to (rarity[r] ?: "§f")
        }.toMap()
    }

    private fun rarityColor(name: String) = colors[name.trim()] ?: "§f"

    private const val RARITIES = """
Alchemage|rare
Alchemist|uncommon
An|uncommon
Andrew|uncommon
Anita|uncommon
Archaeologist|rare
Archeologist|rare
Arthur|uncommon
Baker|legendary
Banker Broadjaw|uncommon
Bartender|rare
Bednom|uncommon
Beth|legendary
Bruuh|legendary
Carpenter|rare
Carrot King Avatar|legendary
Chantelle|rare
Chief Scorn|legendary
Chunk|uncommon
Clerk Seraphine|legendary
Cold Enjoyer|rare
Combat Merchant|uncommon
Dalbrek|rare
Dante Goon|legendary
Duke|uncommon
Dulin|legendary
Duncan|rare
Dusk|uncommon
Elle|legendary
Emissary Carlton|uncommon
Emissary Ceanna|uncommon
Emissary Fraiser|uncommon
Emissary Sisko|rare
Emissary Wilson|uncommon
Erihann|rare
Fann|rare
Farm Merchant|uncommon
Farmer Jon|uncommon
Farmhand|uncommon
Fear Mongerer|uncommon
Felix|uncommon
Fisherman Gerald|uncommon
Fragilis|rare
Friendly Hiker|uncommon
Frozen Alex|rare
Gary|rare
Gemma|rare
Geonathan Greatforge|uncommon
Ghost of Armorsmith|legendary
Ghost of Baking Specialist|legendary
Ghost of Game Agent|legendary
Ghost of Goon|legendary
Ghost of Warren|legendary
Gimley|uncommon
Gold Forger|rare
Grandma Wolf|rare
Guy|uncommon
Gwendolyn|rare
Hendrik|rare
Hoppity|legendary
Hornum|uncommon
Hungry Hiker|uncommon
Iron Forger|rare
Jack|uncommon
Jacob|uncommon
Jacobus|uncommon
Jamie|uncommon
Jeff|legendary
Jerry|legendary
Jotraeline Greatforge|uncommon
Lazy Miner|rare
Leo|uncommon
Liam|uncommon
Librarian|uncommon
Lift Operator|uncommon
Ludleth|mythic
Lumber Jack|uncommon
Lumina|rare
Lynn|uncommon
Madame Eleanor Q. Goldsworth III|legendary
Maeve|mythic
Marco|rare
Marigold|rare
Mason|uncommon
Master Tactician Funk|rare
Mayor Aatrox|legendary
Mayor Cole|legendary
Mayor Diana|legendary
Mayor Diaz|legendary
Mayor Finnegan|legendary
Mayor Foxy|legendary
Mayor Marina|legendary
Mayor Paul|legendary
Moby|rare
Odawa|uncommon
Old Man Garry|rare
Old Shaman Nyko|uncommon
Ophelia|rare
Oringo|uncommon
Pearl Dealer|uncommon
Pest Wrangler|uncommon
Pest Wrangler?|legendary
Pesthunter Pamela|legendary
Pesthunter Phillip|legendary
Pete|rare
Plumber Joe|uncommon
Puzzler|rare
Queen Mismyla|rare
Queen Nyx|legendary
Ravenous Rhino|mythic
Resident Neighbor|uncommon
Resident Snooty|uncommon
Rhys|uncommon
Romero|rare
Royal Resident|rare
Rusty|rare
Ryan|uncommon
Ryu|uncommon
Sam|legendary
Sargwyn|uncommon
Scout Scardius|uncommon
Seymour|rare
Shaggy|uncommon
Sherry|rare
Shifty|rare
Sirius|legendary
Spaceman|special
Spider Tamer|rare
St. Jerry|rare
Stella|uncommon
Tal Ker|legendary
Tammy|rare
Tarwen|uncommon
Taylor|special
Terry|uncommon
Tia the Fairy|rare
Tom|uncommon
Tomioka|rare
Trevor|uncommon
Trinity|rare
Tyashoi Alchemist|rare
Tyzzo|rare
Vargul|legendary
Vex|uncommon
Vincent|legendary
Vinyl Collector|rare
Weaponsmith|uncommon
Wizard|uncommon
Xalx|uncommon
Zog|rare
"""
}
