package dev.ice.config

import com.google.gson.GsonBuilder
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files

/** Позиция элемента HUD в масштабированных координатах экрана (как Position в SkyHanni, но без якорей). */
class Position() {
    var x: Int = 0
    var y: Int = 0
    var scale: Float = 1f

    constructor(x: Int, y: Int, scale: Float = 1f) : this() {
        this.x = x
        this.y = y
        this.scale = scale
    }

    fun set(other: Position) {
        x = other.x
        y = other.y
        scale = other.scale
    }

    fun copy() = Position(x, y, scale)
}

enum class WhenToShow(val displayName: String) {
    ALWAYS("Always"),
    VACUUM("With vacuum"),
    LASSO("With lasso"),
    VACUUM_OR_LASSO("Vacuum or lasso"),
}

class FarmingFortuneConfig {
    var enabled = false
    var onlyWithFarmingTool = false
    var compactFormat = false
    var showPestBonusFortune = false
    var hideMissingFortuneWarnings = false
    var bonusFortuneChat = false
    var bonusFortuneTitle = false
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 100)
    }
}

class PestDisplayConfig {
    var enabled = false
    var whenToShow = WhenToShow.ALWAYS
    /** The HUD with the pest count per plot (the plot highlight is a separate option). */
    var showHud = true
    /** Подсветка участков с вредителями в мире (как в PestFinder SkyHanni). */
    var highlightPlots = false
    /** SkyHanni PestSpawn "Show Title": big title "3 Pests Spawned in wheat!" when pests spawn. */
    var spawnTitle = false
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 150)
    }
}

class PestCooldownConfig {
    var enabled = false
    var showLastSpawn = false
    var showCooldown = true
    var showAverage = false
    var onlyWithFarmingTool = false
    var cooldownOverWarning = false
    var cooldownWarningTime = 10
    var pestSpawnChatMessage = false

    /**
     * Keep the lowest cooldown after a pest spawn: the tab list recalculates the cooldown with the armor/equipment
     * you wear NOW, but the real cooldown was fixed when the pest spawned (equipment swapping).
     */
    var keepLowestCooldown = false

    /** SkyHanni "Custom Pest Cooldown": after a pest spawns, the cooldown is set to this time (equipment swapping). */
    var customCooldown = true
    var customCooldownTime = 135
    var customCooldownTimeFinnegan = 75
    /** Treat Finnegan's "Pest Eradicator" perk as active even if it is not seen in the tab list. */
    var forceFinnegan = false

    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 200)
    }
}

/**
 * Код клавиши (Minecraft 26.3, ввод на SDL3):
 *  -1 — не назначена;
 *  <= -1000 — кнопка мыши (MOUSE_OFFSET - номер SDL-кнопки);
 *  остальное — SDL-сканкод клавиатуры (как InputConstants.KEY_*).
 */
object Keys {
    const val NONE = -1
    const val MOUSE_OFFSET = -1000

    fun mouse(button: Int) = MOUSE_OFFSET - button
    fun isMouse(code: Int) = code <= MOUSE_OFFSET
    fun mouseButton(code: Int) = MOUSE_OFFSET - code
}

/** Garden Keybinds: SkyHanni GardenCommandsConfig (teleports) + GardenCustomKeybinds (farming controls). */
class GardenWarpConfig {
    var homeHotkey = Keys.NONE
    var sethomeHotkey = Keys.NONE
    var barnHotkey = Keys.NONE

    // Farming keybinds: while farming in your own Garden (not in the barn / a greenhouse) with a farming
    // tool these keys replace the Minecraft ones. NONE = the Minecraft key stays as it is.
    var attack = Keys.NONE
    var useItem = Keys.NONE
    var left = Keys.NONE
    var right = Keys.NONE
    var forward = Keys.NONE
    var back = Keys.NONE
    var jump = Keys.NONE
    var sneak = Keys.NONE
}

/** Farming QoL: Block mouse - no camera movement while farming in your own Garden with a farming tool. */
class BlockMouseConfig {
    var enabled = false
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 200)
    }
}

/** Mute the break sound of crops - only in the Garden, only crop blocks. */
class MuteCropBreakConfig {
    var enabled = false
}

/** Sprayonator Cooldown HUD: time left of the spray on each plot. */
class SprayonatorConfig {
    var enabled = false
    /** Every sprayed plot, not only the one you stand on. */
    var showAllPlots = true
    /** Hide the "not sprayed" line when the current plot has no spray. */
    var hideWhenNotSprayed = false
    /** Title + sound + chat when a spray runs out. */
    var expireAlert = false
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 250)
    }
}

/** A spray on one plot: material and when it runs out (epoch ms). */
class SprayEntry(var material: String = "", var expiresAt: Long = 0L, var alerted: Boolean = false)

/** Farming QoL: Block Refusing Visitor Rewards (SkyHanni VisitorRewardWarning "Block Refusing Reward"). */
class VisitorRewardsConfig {
    var blockRefusing = false
    var items: MutableSet<String> = dev.ice.data.VisitorRewards.defaults.toMutableSet()
    /** SkyHanni "Block Refusing Brass" (Garden currency, was Copper): no refusing an offer that pays this many coins per Brass or less. */
    var blockCheapBrass = false
    var coinsPerBrass = 6_000
}

/** Farming -> Visitor -> Visitor HUD (Wallahi's Visitor List). */
class VisitorHudConfig {
    var enabled = false
    var showNames = true
    var showTimer = true
    /** Next visitor comes 3x faster while farming: show that time too. */
    var farmingEstimate = true
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 300)
    }
}

/** Farming -> Events: Jacob's Contest and Harvest Feast (current and next). */
class FarmingEventsConfig {
    var jacob = false
    var harvestFeast = false
    var showOutsideGarden = false
    /** Title + chat + sound before the next Jacob's Contest starts. */
    var contestWarning = false
    var contestWarningTime = 60
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 300)
    }
}

/** Farming -> DNA Analyzer Solver (SkyHanni). */
class DnaSolverConfig {
    var enabled = false
    /** Cancel clicks on the close button (slot 49) while solving. */
    var blockClose = true
    /** Hide the tooltips of the DNA pieces. */
    var hideTooltips = true
}

/** Farming -> Squeaky Mousemat Helper: yaw / pitch per crop ("yaw pitch"). */
class MousematConfig {
    var enabled = false
    var angles: MutableMap<String, String> = mutableMapOf()

    companion object {
        val CROPS = listOf(
            "Wheat", "Carrot", "Potato", "Pumpkin", "Melon", "Sugar Cane", "Cactus", "Cocoa Beans", "Mushroom",
            "Nether Wart", "Sunflower", "Moonflower", "Wild Rose",
        )
        /** SkyHanni CustomAnglesConfig defaults. */
        val DEFAULTS = mapOf(
            "Wheat" to "90 0", "Carrot" to "-90 2.8", "Potato" to "-90 2.8", "Pumpkin" to "90 -58.5",
            "Melon" to "90 -58.5", "Sugar Cane" to "-135 0", "Cactus" to "-90 0", "Cocoa Beans" to "180 -45",
            "Mushroom" to "116.5 0", "Nether Wart" to "90 0", "Sunflower" to "45 0", "Moonflower" to "45 0",
            "Wild Rose" to "45 0",
        )
    }
}

class FarmingConfig {
    var dnaSolver = DnaSolverConfig()
    var mousemat = MousematConfig()
    var muteCropBreak = MuteCropBreakConfig()
    /** Don't render rain in the Garden (visual only). */
    var hideGardenRain = false
    /** Farming QoL: hide the "[NPC] Feast Chef Ted:" chat messages. */
    var hideFeastChef = false
    /** Farming QoL: crops instead of tools in the "Farming Toolkit" menu (SkyHanni Replace Menu Icons). */
    var replaceToolkitIcons = false
    var blockMouse = BlockMouseConfig()
    var warps = GardenWarpConfig()
    var farmingFortune = FarmingFortuneConfig()
    var pestDisplay = PestDisplayConfig()
    var pestCooldown = PestCooldownConfig()
    var sprayonator = SprayonatorConfig()
    var visitorRewards = VisitorRewardsConfig()
    var visitorHud = VisitorHudConfig()
    var events = FarmingEventsConfig()
}

class CorpseAnnounceConfig {
    var enabled = false
    var onlyInParty = false
    /** Mineshaft name from the scoreboard (SkyHanni MineshaftDetection), e.g. "Topaz 1". */
    var showName = false
    var showTypes = true
    /** "!pt <your name>" at the start of the message (party transfer request). */
    var partyTransfer = false
    var localMessage = false
}

/** Mining QoL. */
class MiningQolConfig {
    /** Warn when Mineshaft pity (Pity tab widget) doesn't grow while you mine pity blocks in the Glacite Tunnels. */
    var pityWarning = false
    /** Mute the Organ Donor accessory pings (note block harp) in a Mineshaft once all corpses are found (SkyHanni). */
    var muteOrganDonor = false
}

/** Mining -> Corpse Highlight: corpses in the Glacite Mineshaft get a box (depth tested, not Vanguard), until looted. */
class CorpseHighlightConfig {
    var enabled = false
    var style = HitboxStyle.FILLED_OUTLINE
    /** Box: a 1x1x1 cube on the ground, or the armor stand's own hitbox. */
    var armorStandBox = false
    var lapisColor = CustomColor(0xFF3F76E4.toInt())
    var tungstenColor = CustomColor(0xFFC8C8C8.toInt())
    var umberColor = CustomColor(0xFFD2782D.toInt())
}

class MiningConfig {
    var corpseAnnounce = CorpseAnnounceConfig()
    var qol = MiningQolConfig()
    /** Old configs saved it as "corpseEsp". */
    @com.google.gson.annotations.SerializedName(value = "corpseHighlight", alternate = ["corpseEsp"])
    var corpseHighlight = CorpseHighlightConfig()
    var scatha = ScathaConfig()
    /** Mines of Divan: the Metal Detector treasure chest (waypoint + tracer), like SkyHanni's solver. */
    var metalDetector = false
    var structureFinder = StructureFinderConfig()
}

/** Mining -> Structure Finder (Crystal Hollows Wishing Compass + auto mark). */
class StructureFinderConfig {
    var enabled = false
    var autoMark = false
}

/** Mining -> Scatha Mining (Crystal Hollows). */
class ScathaConfig {
    var hud = false
    var scathaSpawnAlert = false
    var abilityReadyAlert = false
    /** "Scatha pet dropped after N Scatha kills" in chat. */
    var petDropMessage = false
    /** Alert texts (& color codes). */
    var scathaAlertText = DEFAULT_SCATHA_ALERT
    var abilityAlertText = DEFAULT_ABILITY_ALERT
    /** HUD lines. */
    var showPets = true
    var showScathas = true
    var showWorms = true
    var showSinceLastPet = true
    var showTunnelVision = true
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 160)
        const val DEFAULT_SCATHA_ALERT = "&c&lSCATHA!"
        const val DEFAULT_ABILITY_ALERT = "&a&lTUNNEL VISION READY!"
    }
}

/** Scatha Mining counters of one profile. */
class ScathaStats {
    var wormKills = 0L
    var scathaKills = 0L
    var rarePets = 0L
    var epicPets = 0L
    var legendaryPets = 0L
    var scathaKillsAtLastDrop = 0L
}

/** Fishing -> HotSpot. */
class HotspotConfig {
    var finder = false
    /** Title and sound when a hotspot is found (besides the chat message). */
    var finderTitle = false
    /** The hotspot area on the water: color / style (outline, filled, filled outline) / thickness. */
    var radius = HitboxSetting(0x80FF55FF.toInt())
    /** Color of the area by the hotspot perk instead of [radius]'s color. */
    var colorByPerk = true
    /** Hide the Fire Veil Wand flames at hotspots (Backwater Bayou). */
    var hideFireVeil = false
    /** Hotspot auto share to party chat (the [PARTY] / [ALL] buttons are always with the found message). */
    var autoShare = false
    /** Finder waypoint: "HOTSPOT" + perk + distance at each hotspot, seen through walls, and a beam. */
    var waypoint = true
    /** Islands where the finder announces hotspots (island name -> on). */
    var finderIslands: MutableMap<String, Boolean> = mutableMapOf()

    companion object {
        val FINDER_ISLANDS = listOf("Backwater Bayou", "Lotus Atoll", "Crimson Isle")
    }
}

/** Fishing sea creature features (Feesh). Lists: creature name -> on (missing = Feesh default, rare ones on). */
class SeaCreatureConfig {
    var compactMessage = false
    var hideMessage = false
    var rareAlert = false
    /** Accept share from party chat: party members' rare catches (their Feesh / ICE / SkyHanni messages) as alerts. */
    var acceptParty = false
    var acceptPartyList: MutableMap<String, Boolean> = mutableMapOf()
    var alertList: MutableMap<String, Boolean> = mutableMapOf()
    var shareParty = false
    var shareList: MutableMap<String, Boolean> = mutableMapOf()
    /** Alert / share cocooned creatures of those lists too. */
    var includeCocooned = false
    var hpHud = false
    var hpList: MutableMap<String, Boolean> = mutableMapOf()
    var hpPosition = DEFAULT_HP_POSITION.copy()
    /** Your Nessie / Giant Isopod catch to all chat (Feesh format: "x: 1, y: 2, z: 3 | Nessie spawned at Zone | @id"). */
    var allChatNessie = false
    var allChatIsopod = false
    /** Hide other players within 10 blocks of any rare sea creature. */
    var hidePlayers = false
    /** Fishing QoL -> Rare catch stats: time and sea creatures it took to catch each rare one of the alert list. */
    var rareStats = false
    /** Since the last catch of each rare creature: name -> progress. */
    var rareProgress: MutableMap<String, RareProgress> = mutableMapOf()
    /** Rare Drops: alert (own and party members'), share to party chat, stats (lists: drop name -> on, missing = on). */
    var dropAlert = false
    var dropAlertList: MutableMap<String, Boolean> = mutableMapOf()
    /** Party members' drops (their Feesh / ICE messages) as alerts. */
    var dropAcceptParty = false
    var dropAcceptPartyList: MutableMap<String, Boolean> = mutableMapOf()
    var dropShare = false
    var dropShareList: MutableMap<String, Boolean> = mutableMapOf()
    var dropStats = false
    /** Since the last drop of each item: name -> progress. */
    var dropProgress: MutableMap<String, DropProgress> = mutableMapOf()

    companion object {
        val DEFAULT_HP_POSITION = Position(5, 200)
    }
}

/** Sea creatures caught (all / its own sea creature) and fishing time since the last drop of one item. */
class DropProgress {
    var creatures = 0
    var source = 0
    var millis = 0L
}

/** Sea creatures caught and fishing time since the last catch of one rare creature. */
class RareProgress {
    var creatures = 0
    var millis = 0L
}

class FishingConfig {
    var hotspot = HotspotConfig()
    var seaCreatures = SeaCreatureConfig()
    /** Fishing QoL: no rain / thunder on Backwater Bayou and Lotus Atoll (visual only). */
    var hideWeather = false
    /** HotSpot: the hotspot edge particles aren't shown (still read for HotSpot Radius). */
    var hideHotspotParticles = false
    /** Fishing QoL: other players' bobbers (and lines) aren't drawn. */
    var hideOtherBobbers = false
    var bait = BaitConfig()
}

/** Fishing -> Bait: Bait HUD (Wallahi's) and an alert when the bait runs low. */
class BaitConfig {
    var hud = false
    var alert = false
    /** Alert when this many baits or fewer are left. */
    var threshold = 16
    /** Title / chat text of the alert ("&" color codes). */
    var text = DEFAULT_TEXT
    var position = DEFAULT_POSITION.copy()

    companion object {
        const val DEFAULT_TEXT = "&eOut of bait soon!"
        val DEFAULT_POSITION = Position(5, 540)
    }
}

/** Dungeons tab. */
class DungeonsConfig {
    var requeue = RequeueConfig()
    var posMessages = PosMessagesConfig()
    /** Dungeon QoL (in the Catacombs only). */
    var hideRareDrops = false
    var hideBossMessages = false
    var hideBlessings = false
    /** "x activated a terminal! (3/7)" / device / lever: in chat and Hypixel's title on screen. */
    var hideTerminalMessages = false
    /** Terminal message hider: title when a section is done ("(7/7)"); & color codes. */
    var sectionDoneText = DEFAULT_SECTION_DONE
    var muteEssenceSound = false
    var titles = DungeonTitlesConfig()
    var leapMessage = LeapMessageConfig()

    companion object {
        const val DEFAULT_SECTION_DONE = "&a&lSection Done!"
    }
}

/** Dungeons -> Custom Leap Message: party chat message when you leap to a player (own text per player). */
class LeapMessageConfig {
    var enabled = false
    /** For players without their own message; empty = nothing. {name} = the player. */
    var defaultMessage = "Leaped to {name}!"
    var players: MutableList<LeapPlayer> = mutableListOf()
}

class LeapPlayer {
    var name = ""
    /** Found from the name (tab list / Mojang): the message follows the player after a name change. */
    var uuid = ""
    var message = ""
    /** Own note (e.g. who it is), so you still know the player after a name change. */
    var note = ""
}

/** Dungeons -> Dungeon Titles: a HUD with terminals stage, party pos messages and melody. */
class DungeonTitlesConfig {
    var enabled = false
    var terminals = true
    var posMessages = true
    var melody = true
    var position = Position(200, 70, 1.5f)

    companion object {
        val DEFAULT_POSITION = Position(200, 70, 1.5f)
    }
}

/** Dungeons -> Pos Messages (Odin's Positional Messages). */
class PosMessagesConfig {
    var enabled = false
    var onlyDungeons = true
    var showPositions = true
    /** Cylinder height of "at" messages in tenths of a block (0.1..5.0). */
    var heightTenths = 2
    var showMessage = true
    /** Size of the message text in tenths (0.1..4.0). */
    var messageSizeTenths = 10
    var messages: MutableList<PosMessage> = mutableListOf()
}

/** One positional message: "at" (x y z + distance) or "in" (box x y z - x2 y2 z2). */
class PosMessage {
    var x = 0.0
    var y = 0.0
    var z = 0.0
    var x2: Double? = null
    var y2: Double? = null
    var z2: Double? = null
    var distance: Double? = null
    /** Delay in ticks before it is sent. */
    var delay = 0
    var color = 0xFF55FF55.toInt()
    var message: String? = null
    /** false = only drawn, not sent. */
    var send = true
}

/** Kuudra -> Kuudra QoL. */
class KuudraConfig {
    var requeue = RequeueConfig()
    var uselessMessageHider = false
    /** Messages hidden by the Useless message hider. */
    var hideElle = true
    /** Kuudra -> Theme: the arena drawn as a desert (sand / sandstone instead of netherrack / blackstone), visual only. */
    var desertTheme = false
}

/** Один командный бинд: клавиша, команда, острова (пусто = все) и включён ли он. */
class CommandKeybind() {
    var key: Int = Keys.NONE
    var command: String = ""
    var islands: MutableList<String> = mutableListOf()
    var enabled: Boolean = true

    constructor(key: Int, command: String) : this() {
        this.key = key
        this.command = command
    }
}

/** Custom Highlight: your own rules (what to box, where, color, sound). */
class CustomHighlightConfig {
    var rules: MutableList<HighlightRule> = mutableListOf()
}

/** What a highlight rule looks for; [field] = the label of its text box (null = none). */
enum class HighlightType(val displayName: String, val field: String?, val hint: String) {
    NAME("Name or hologram text", "NAME CONTAINS", "Matches text displayed above an entity."),
    SPECIES("Minecraft mob species", "MOB TYPE", "Minecraft mob type, e.g. zombie, enderman, wolf."),
    MOUNTED("Mounted mob and rider", "NAME OR TYPE CONTAINS (OPTIONAL)", "Mobs riding something and what they ride."),
    HELMET("Wearing a helmet", "ITEM CONTAINS", "Item name or id on the head, e.g. Diamond Helmet."),
    CHESTPLATE("Wearing a chestplate", "ITEM CONTAINS", "Item name or id on the chest."),
    LEGGINGS("Wearing leggings", "ITEM CONTAINS", "Item name or id on the legs."),
    BOOTS("Wearing boots", "ITEM CONTAINS", "Item name or id on the feet."),
    HOLDING("Holding an item", "ITEM CONTAINS", "Item name or id in the main hand."),
    PARTICLE("Particle effect", "PARTICLE ID", "Particle type id, e.g. flame, happy_villager, dust."),
}

class HighlightRule {
    /** Shown in the list (empty = made from the type and text). */
    var name = ""
    var type = HighlightType.NAME
    var text = ""
    /** NAME only: the max HP in the name tag ("100M" ok), empty = any. */
    var maxHp = ""
    /** Empty = everywhere. */
    var islands: MutableList<String> = mutableListOf()
    /** Old configs (4.1.4): the color as a number; moved to [customColor] on load. */
    var color = 0xFFFFFFFF.toInt()
    var customColor: CustomColor? = null
    /** Outline / Filled / Filled + Outline. */
    var style = HitboxStyle.OUTLINE
    /** Line thickness, 0.5..4.0. */
    var thickness = 1.0
    var sound = false
    /** Sound of this rule (SoundEntry.id, "default" = ICE's). */
    var soundId = "default"
    var enabled = true

    /** The rule's color (chroma too). */
    val colorSetting: CustomColor get() = customColor ?: CustomColor(color).also { customColor = it }

    fun displayName(): String = name.ifBlank { text.ifBlank { type.displayName } }

    fun copy(): HighlightRule = HighlightRule().also {
        it.soundId = soundId
        it.name = name; it.type = type; it.text = text; it.maxHp = maxHp; it.islands = islands.toMutableList()
        it.color = color; it.sound = sound; it.enabled = enabled
        it.customColor = CustomColor(colorSetting.argb).also { c -> c.chroma = colorSetting.chroma }
        it.style = style; it.thickness = thickness
    }

    fun setFrom(o: HighlightRule) {
        name = o.name; type = o.type; text = o.text; maxHp = o.maxHp; islands = o.islands.toMutableList()
        color = o.color; sound = o.sound; soundId = o.soundId; enabled = o.enabled
        customColor = CustomColor(o.colorSetting.argb).also { c -> c.chroma = o.colorSetting.chroma }
        style = o.style; thickness = o.thickness
    }
}

class CommandKeybindsConfig {
    var entries: MutableList<CommandKeybind> = mutableListOf()
}

/** Цвет, выбранный пользователем: ARGB и опциональный режим "радуга" (оттенок меняется со временем). */
class CustomColor() {
    var argb: Int = 0xCCFFFFFF.toInt()
    var chroma: Boolean = false

    constructor(argb: Int) : this() {
        this.argb = argb
    }

    /** Цвет для текущего кадра (с учётом радуги, прозрачность сохраняется). */
    fun current(): Int {
        if (!chroma) return argb
        val hue = (System.currentTimeMillis() % 4000L) / 4000f
        return (argb and 0xFF000000.toInt()) or hsvToRgb(hue, 0.8f, 1f)
    }

    companion object {
        /** HSV -> 0xRRGGBB (без AWT). */
        fun hsvToRgb(h: Float, s: Float, v: Float): Int {
            val i = (h * 6).toInt() % 6
            val f = h * 6 - (h * 6).toInt()
            val p = v * (1 - s)
            val q = v * (1 - f * s)
            val t = v * (1 - (1 - f) * s)
            val (r, g, b) = when (i) {
                0 -> Triple(v, t, p)
                1 -> Triple(q, v, p)
                2 -> Triple(p, v, t)
                3 -> Triple(p, q, v)
                4 -> Triple(t, p, v)
                else -> Triple(v, p, q)
            }
            return ((r * 255).toInt() shl 16) or ((g * 255).toInt() shl 8) or (b * 255).toInt()
        }
    }
}

class SlayerHighlightConfig {
    /** Fix Ghast Sounds (Crimson Isle only): ghast sounds Hypixel plays while you hit a slayer boss. */
    var muteGhastSounds = false
}

/** How a hitbox is drawn. */
enum class HitboxStyle(val displayName: String) {
    OUTLINE("Outline"),
    FILLED("Filled"),
    FILLED_OUTLINE("Filled + Outline"),
}

/** One hitbox highlight: on/off, color, visual size (1.0..2.0), style and line thickness. Also used for tracers. */
class HitboxSetting() {
    var enabled = false
    var color = CustomColor(0xCC55FF55.toInt())
    var scale = 1.0
    var style = HitboxStyle.OUTLINE
    /** Line thickness multiplier (1.0 = default), 0.5..4.0. For tracers: the line width. */
    var thickness = 1.0

    constructor(argb: Int) : this() {
        color = CustomColor(argb)
    }
}

/** Settings of one slayer: own boss + its minibosses. */
class SlayerBossSettings {
    var enabled = false
    var ownBoss = HitboxSetting(0xCC55FF55.toInt())
    var minibosses = HitboxSetting(0xCC55FFFF.toInt())
}

/** Per-slayer highlights (v2 Slayer tab). */
class SlayersConfig {
    var revenant = SlayerBossSettings()
    var tarantula = SlayerBossSettings()
    /** Tarantula: egg sacs ("SHOOT ME!"). */
    var eggSacs = HitboxSetting(0xCCFFFF55.toInt())
    var sven = SlayerBossSettings()
    /** Sven Tier V (alpha): the 4 wolves with your "SLAYER BOSS" tag next to Packmaster Soul. */
    /** T5 Solver: only the Alpha Chief Packmaster Soul is possessing (the one to kill), in the boss's color. */
    var t5Solver = false
    /** T5 Solver: the Alpha Chiefs that aren't possessed (all while none is) and their nametags are not rendered. */
    var hideWrongWolves = false
    var voidgloom = SlayerBossSettings()
    /** Voidgloom: thrown beacon and the placed beacon block. */
    var beacon = HitboxSetting(0xCCFF5555.toInt())
    var inferno = SlayerBossSettings()
    /** Inferno Demonlord attunement colors: boss + demons in the color of the dagger attunement (color fixed, style/size/thickness here). */
    var attunement = HitboxSetting(0xCCFFFFFF.toInt())
    /** Fire Pillar: HUD timer + title when the pillar spawns (Crimson Isle). */
    var firePillar = false
    var firePillarPosition = Position(5, 100)
    /** Inferno Demonlord demons: Quazii (wither skeleton) and Typhoeus (piglin), each with its own color. */
    var quazii = HitboxSetting(0xCCAA55FF.toInt())
    var typhoeus = HitboxSetting(0xCCFFAA00.toInt())
    var vampire = SlayerBossSettings()

    // Slayers QoL
    /** Cocoon warning: title + sound when your slayer boss / a slayer miniboss is cocooned (own texts, & color codes). */
    var cocoonBoss = false
    var cocoonBossText = DEFAULT_COCOON_BOSS
    var cocoonMiniboss = false
    var cocoonMinibossText = DEFAULT_COCOON_MINIBOSS
    /** Title + sound when your slayer boss spawns (scoreboard "Slay the boss!", like Skyblocker). */
    var spawnAlert = false
    /** Hide Hypixel's "Strike using the ... attunement on your dagger!" and Hellion Shield messages. */
    var hideDaggerMessages = false
    /** Chat: time from quest start to boss spawn. */
    var spawnTime = false
    /** Chat: time from boss spawn to kill. */
    var killTime = false
    /** Maddox Hider: hide Maddox's slayer quest messages (the mod still reads them). */
    var maddoxHider = false
    /** Which messages are hidden (key -> hidden); a missing key = hidden. */
    var maddoxHidden: MutableMap<String, Boolean> = mutableMapOf()

    companion object {
        const val DEFAULT_COCOON_BOSS = "&c&lSlayer Boss Cocooned!"
        const val DEFAULT_COCOON_MINIBOSS = "&b&lMiniboss Cocooned!"
    }
}

class SlayerConfig {
    /** Mute Slayers Sounds (the name "highlight" is kept so saved configs still load). */
    var highlight = SlayerHighlightConfig()
    var slayers = SlayersConfig()
}

/** Состояние меню: какие раскрывающиеся разделы открыты. */
class UiConfig {
    var expandedSections: MutableList<String> = mutableListOf()
    /** Last open tab of the settings and of /profit (opened again next time). */
    var lastTab = ""
    var lastProfitTab = ""
    /** GUI style (Theme.Style name): DEFAULT, DARK, LIGHT, PINK, TRANSPARENT. */
    var style = "DEFAULT"
    /** Settings layout like the old NoammAddons: tabs | sections of the tab | options of the section. */
    var columns = true
    /** Last open section per tab (columns layout). */
    var lastSections: MutableMap<String, String> = mutableMapOf()
}

/** Experimentation Table (из SkyHanni: Experiment Addons + Superpairs). */
class ExperimentsConfig {
    var addonsEnabled = false
    var highlightNextClick = false
    var preventMisclicks = false
    var showUltrasequencerNumbers = false
    var superpairsKeepVisible = false
}

class PetCandyConfig {
    var enabled = false
}

/** Chat Commands (Odin): channels, delay, auto confirm, each command's switch (missing = on). */
class ChatCommandsConfig {
    var party = false
    var guild = false
    var privateChat = false
    var coop = false
    /** ms before running a command (against "Woah slow down"). */
    var delay = 350
    /** !inv invites right away instead of a "click to invite" message. */
    var autoConfirm = false
    var commands: MutableMap<String, Boolean> = mutableMapOf()
}

/** File "ICE/Chat Commands/blocked.json": players whose chat commands are ignored (UUID -> name). */
class BlockedPlayersFile {
    var players: MutableMap<String, String> = mutableMapOf()
}

/** Inventory -> Sack Display (SkyHanni SackDisplay): the contents of your sacks next to an open sack. */
class SackDisplayConfig {
    var enabled = false
    /** false = by price (default), true = by amount; switched by clicking the HUD. */
    var sortByAmount = false
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var maxItemLines = 20
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 60)
    }
}

class InventoryConfig {
    var sackDisplay = SackDisplayConfig()
    var huntingBox = HuntingBoxValueConfig()
    var activePet = ActivePetConfig()
    var itemRarity = ItemRarityConfig()
    var inventorySearch = InventorySearchConfig()
    var priceTooltip = PriceTooltipConfig()
    var enchantColors = EnchantColorsConfig()
    var enchantBookLabels = EnchantBookLabelConfig()
}

/** Inventory -> Highlight Active Pet. */
class ActivePetConfig {
    var enabled = false
    var color = CustomColor(0xCC55FF55.toInt())
}

enum class ItemRarityStyle(val displayName: String) {
    FILLED("Filled"), OUTLINE("Outline"), FILLED_OUTLINE("Filled Outline"), CIRCLE("Circle"),
}

/** Inventory -> Item Rarity. */
class ItemRarityConfig {
    var enabled = false
    var drawOnHotbar = true
    var opacity = 30
    var style = ItemRarityStyle.FILLED
    var hypixelColors = false
}

/** Inventory -> Inventory Search (Ctrl+F in a menu). */
class InventorySearchConfig {
    var enabled = false
    var ignoreCaps = true
    var searchLore = true
    var highlightColor = CustomColor(0x80FFFF55.toInt())
    /** "Keep the field open". */
    var pinned = false
}

/** Inventory -> Price Tooltip. */
class PriceTooltipConfig {
    var enabled = false
    var showNpc = true
    var showLowestBin = true
    var showBazaarBuy = true
    var showBazaarSell = true
}

/** Inventory -> Enchant Colors. */
class EnchantColorsConfig {
    var enabled = false
    var levelsAsNumbers = true
    var boldMaxLevel = true
    var maxColor = CustomColor(0xFFFFAA00.toInt())
    var highColor = CustomColor(0xFFFFAA00.toInt())
    var normalColor = CustomColor(0xFF00AAAA.toInt())
    var badColor = CustomColor(0xFFAAAAAA.toInt())
}

/** Inventory -> Enchant Book Labels. */
class EnchantBookLabelConfig {
    var enabled = false
    var abbreviation = true
    var showLevel = true
}

/** Inventory -> Hunting Box Value (SkyHanni HuntingBoxValue): the value of the shards on the open Hunting Box page. */
class HuntingBoxValueConfig {
    var enabled = false
    /** false = by price (default), true = by amount; switched by clicking the display. */
    var sortByAmount = false
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var maxItemLines = 20
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 60)
    }
}

/** Amount of one item in your sacks (key = item name); [id] is the SkyBlock id for its price / icon. */
class SackItem(var id: String = "", var amount: Long = 0L)

/** Safari / Hunting -> Floor Drop highlight: items lying on the ground get a box (depth tested, visual only). */
class FloorDropConfig {
    var highlight = HitboxSetting(0xCCFFD700.toInt())
    /** Hideon highlight (shulkers): Safari any, Galatea green ones (Hideonleaf), Torrhus Canyon any (Hideonsun). */
    var hideon = HitboxSetting(0xCCFF55FF.toInt())
}

/** Safari -> Hideyho Finder, Rockmite Finder, Safari Shard Checklist. */
class SafariFindersConfig {
    var hideyho = HitboxSetting(0xCC55FFFF.toInt())
    /** Color once Hideyho has hidden ("No peeking!" -> find him). */
    var hideyhoFindColor = CustomColor(0xCCFF5555.toInt())
    var rockmite = HitboxSetting(0xCCFFAA00.toInt())
    var shards = SafariShardsConfig()
    /** Honeybugs of the Forest biome (they come out of a punched beehive): the hives full of honey (with a Honeybug inside) are marked. */
    var bee = HitboxSetting(0xCCFFCC00.toInt())
    /** Duplicos of the Haunted biome (a random block, often out of place). */
    var duplico = HitboxSetting(0xCCAA55FF.toInt())
    /** Title (+ sound) when a SPARKLING critter shows up in the Safari. */
    var sparkling = false
    var sparklingText = "SPARKLING CRITTER!"
    var sparklingColor = CustomColor(0xFFFFD700.toInt())
}

class SafariShardsConfig {
    var enabled = false
    /** Party chat (or own chat when solo) "[Cavern] Done!" when every shard of a biome is caught. */
    var announceDone = false
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 200)
    }
}

/** Dungeons / Kuudra -> Requeue: /instancerequeue after a run (Kuudra: won or lost). */
class RequeueConfig {
    var enabled = false
    /** Seconds after the run ends (0-5). */
    var delay = 3
    /** Stop when a player leaves / is kicked from the party. */
    var disableOnLeave = true
    /** Title on screen: "Requeue" when it is sent, "Requeue cancelled" when it is stopped. */
    var alert = false
}

/** Ordered Waypoints tab: groups of waypoints per island, walked in order (port of Wallahi's). */
class WaypointsConfig {
    var enabled = false
    /** Line to the next waypoint of an ordered group. */
    var showLine = true
    /** Next waypoint once you are this close to it (blocks, 1-10). */
    var activationRadius = 3
    var throughWalls = true
    var showNames = true
    var style = HitboxStyle.FILLED_OUTLINE
    var color = CustomColor(0xCC55FF55.toInt())
    /** Tracer width (1-8). */
    var tracerWidth = 2
    var groups: MutableList<WaypointGroup> = mutableListOf()
}

class WaypointGroup {
    var name = "New group"
    /** Island it shows on; empty = every island. */
    var island = ""
    /** Ordered: only the current / next / previous point is shown and it moves on as you reach the next one. */
    var ordered = true
    var enabled = true
    /** Own color for all of its waypoints (null = each waypoint's own). */
    var color: CustomColor? = null
    var waypoints: MutableList<Waypoint> = mutableListOf()
    @Transient
    var currentIndex = 0
}

class Waypoint() {
    var x = 0
    var y = 0
    var z = 0
    var name = ""
    var color = 0xCC55FF55.toInt()
    var enabled = true

    constructor(x: Int, y: Int, z: Int, name: String, color: Int) : this() {
        this.x = x; this.y = y; this.z = z; this.name = name; this.color = color
    }

    fun center() = doubleArrayOf(x + 0.5, y + 0.5, z + 0.5)
}

/** /ice sound: own sounds (.ogg files) and game sounds, and which one each alert plays. */
class SoundsConfig {
    var library: MutableList<SoundEntry> = mutableListOf()
    /** Alert key (Sounds.Alert) -> SoundEntry.id; missing / "default" = ICE's default sound. */
    var selected: MutableMap<String, String> = mutableMapOf()
}

class SoundEntry {
    var id = ""
    var name = ""
    /** "file" (an .ogg in config/ICE/sounds) or "game" (a Minecraft sound id). */
    var type = "file"
    var file = ""
    var gameId = ""
    /** Percent: volume 0-200, pitch 50-200. */
    var volume = 100
    var pitch = 100
}

/** Hunting -> Lasso Display + Lasso Alert. */
class LassoConfig {
    var display = false
    var alert = false
    var notification = true
    var color = CustomColor(0xFF55FF55.toInt())
    var sound = true
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 260)
    }
}

/** Foraging -> Foraging QoL. */
/** Foraging -> Beacon Solver (SkyHanni ForagingBeaconSolver, no HUD). */
class BeaconSolverConfig {
    var enabled = false
    /** Cancel clicks on a button that is already right (hold Ctrl to click anyway). */
    var preventOverClicking = true
    /** Title when the Moonglade Beacon is ready (tab widget "Cooldown: AVAILABLE"). */
    var readyAlert = false
}

class ForagingConfig {
    var beacon = BeaconSolverConfig()
    /** Hide the "TREE GIFT" chat block (Galatea) - from its opening line to the closing one. */
    var hideTreeGifts = false
    /** Which parts of the block are hidden (key -> hidden); a missing key = hidden. */
    var treeGiftHidden: MutableMap<String, Boolean> = mutableMapOf()
}

/** Misc -> Trapper Solver (Trevor the Trapper, The Farming Islands): mob highlight (depth tested), Mob Dead Warning. */
class TrapperConfig {
    var highlight = HitboxSetting(0xCC55FF55.toInt()).also { it.style = HitboxStyle.FILLED_OUTLINE }
    /** Title + sound when the animal dies on its own ("Return to the Trapper soon..."). */
    var mobDeadWarning = false
    /** Better quest accept: with Trevor's "[YES] - [NO]" prompt, a click anywhere with the chat open accepts it. */
    var betterAccept = false
}

/** Profile viewer (personal build only): the Cloudflare Worker that holds the Hypixel key. */
class PvConfig {
    /** e.g. https://ice-api.name.workers.dev */
    var workerUrl = ""
    /** The Worker's ICE_TOKEN (only you know it). */
    var token = ""
}

class MiscConfig {
    var trapper = TrapperConfig()
    /** ICE Cosmetics: players from cosmetics.json on the ICE site drawn as a parrot (downloads the list). */
    var cosmetics = true
    /** 4.3.4: cosmetics turned on once for configs from 4.3.3 (where it was off by default). */
    var cosmeticsDefaultOn = false
    /** Parts: the parrot model (off = normal Steve size), the custom nick, the name color. */
    var cosmeticsModel = true
    /** Hide my own cosmetics (only for me) / everyone else's. */
    var cosmeticsHideOwn = false
    var cosmeticsHideOthers = false
    var cosmeticsUrl = dev.ice.features.Cosmetics.DEFAULT_URL
    /** Updates: check the ICE site for a new version of this build's channel (beta / release). */
    var checkUpdates = false
    /** Download a new version without asking (it's used after a restart). */
    var autoInstallUpdates = false
    /** Meow: " meow" at the end of every chat message you send. */
    var meow = false
    /** The word Meow adds (reset: "meow"). */
    var meowWord = "meow"
    /** Tab Autocomplete (SkyHanni tab complete): Tab completes /gfs item names and /call Abiphone contacts. */
    var tabComplete = false
    var tabCompleteGfs = true
    var tabCompleteCall = true
    var petCandy = PetCandyConfig()
    /** Hide the "[Sacks] +N items" chat messages (the mod still reads them, e.g. for the Slayer Profit Tracker). */
    var hideSackMessages = false
    /** Hide the Grandma Wolf pet's Kill Combo messages (everywhere). */
    var hideKillCombo = false
    /** Misc -> Chat -> Event message hider: the "LEVEL UP! / Event Level / Event Silver" block. */
    var hideEventMessages = false
    /** Hide nametags through walls: mob name tags aren't drawn while a block is in the way. */
    var hideNametagsThroughWalls = false
    var ubik = UbikCubeConfig()
    /** Ubik's Cube: profile id -> when it's ready (ms) / whether the "ready" alert was shown. */
    var ubikEnd: MutableMap<String, Long> = mutableMapOf()
    var ubikAlerted: MutableMap<String, Boolean> = mutableMapOf()
    var deployable = DeployableConfig()
    var chatNotify = ChatNotifyConfig()
}

/** Misc -> Ubik's Cube (Split or Steal in the Rift): cooldown HUD. */
class UbikCubeConfig {
    var enabled = false
    var alert = true
    var onlyWhenReady = false
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 350)
    }
}

/** Misc -> Deployable HUD: power orbs, lanterns, Umberella, flares, Black Hole time left. */
class DeployableConfig {
    var enabled = false
    var showFlux = true
    var showLanterns = true
    var showUmbrella = true
    var showFlares = true
    var showBlackHole = false
    var highestTierOnly = true
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 480)
    }
}

/** Misc -> Chat Notify: a title / sound when a chat message contains a text. */
class ChatNotifyConfig {
    var enabled = false
    var entries: MutableList<ChatNotifyEntry> = mutableListOf()
}

class ChatNotifyEntry {
    var enabled = true
    /** Text the chat message has to contain (case ignored). */
    var message = ""
    /** Title shown; empty = the chat message itself. */
    var notification = ""
    var notify = true
    var color = CustomColor(0xCC55FF55.toInt())
    var sound = true
    /** Sound for this rule (SoundEntry.id, "default" = ICE's). */
    var soundId = "default"
    /** Empty = everywhere. */
    var islands: MutableList<String> = mutableListOf()
}

class TrackedItem {
    var amount = 0L
    var timesGained = 0L
}

/** Saved Pest Profit Tracker data (item name -> amount, pest name -> kills, spray name -> uses). */
class PestProfitData {
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    var kills: MutableMap<String, Long> = mutableMapOf()
    var sprays: MutableMap<String, Long> = mutableMapOf()
    var coins = 0L
    var uptimeSeconds = 0L
}

class PestProfitTrackerConfig {
    var enabled = false
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    /** false = all-time total, true = this session (since game start). */
    var showSession = false
    /** Show only with vacuum / sprayonator in hand, or for a while after killing a pest. */
    var onlyWhenRelevant = true
    var timeDisplayed = 30
    var hideWhileFarming = false
    var maxItemLines = 12
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 120)
    }
}

/** Experiments Profit Tracker data (Total only, like asked: no session). */
class ExperimentsData {
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    /** Item name -> its color code from the reward lore (e.g. "§9"). */
    var colors: MutableMap<String, String> = mutableMapOf()
    var experimentsDone = 0L
    var xpGained = 0L
    /** Coins spent on Experience Bottles to start experiments. */
    var startCost = 0L
    /** Bits spent on bonus charges. */
    var bitCost = 0L
    /** Seconds spent in each experiment type. */
    var timeSpent: MutableMap<String, Long> = mutableMapOf()
}

class ExperimentsTrackerConfig {
    var enabled = false
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var maxItemLines = 12
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 40)
    }
}

/** File "ICE/Profit Trackers/experiments.json". */
class ExperimentsTrackerFile {
    var settings = ExperimentsTrackerConfig()
    var data: MutableMap<String, ExperimentsData> = mutableMapOf()
}

/** Dungeon Profit Tracker data (dungeon reward chests only, no Kuudra). */
class DungeonProfitData {
    /** Item name -> amount / times. */
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    /** Item name -> price id (Bazaar id or auction id). */
    var itemIds: MutableMap<String, String> = mutableMapOf()
    /** Item names priced by lowest BIN (Handles, Necron Dye, Master Skulls, dungeon armor and weapons). */
    var auctionItems: MutableSet<String> = mutableSetOf()
    /** Item name -> color code of its name. */
    var colors: MutableMap<String, String> = mutableMapOf()
    /** Coins paid to open chests. */
    var coinsSpent = 0L
    /** Dungeon Chest Keys used to open chests (priced at display time). */
    var keysUsed = 0L
    /** Kismet Feathers used for chest rerolls (priced at display time). */
    var kismetsUsed = 0L
    /** Chest type ("Bedrock") -> opened. */
    var chests: MutableMap<String, Long> = mutableMapOf()
    /** Floor ("F7", "M7") -> completed runs. */
    var runs: MutableMap<String, Long> = mutableMapOf()
}

class DungeonProfitTrackerConfig {
    var enabled = false
    /** Block Kismet Feather: no chest reroll while the chest has one of [kismetItems] (hold Left Ctrl to bypass). */
    var blockKismet = false
    var kismetItems: MutableSet<String> = mutableSetOf()
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var showSession = false
    /**
     * Essence shard bonus (%) per chest: the chest shows the essence without it, the mod counts it on top
     * (0 = none, 1..13).
     */
    var witherEssenceBonus = 0
    var undeadEssenceBonus = 0
}

/** File "ICE/Profit Trackers/dungeons.json". */
class DungeonTrackerFile {
    var settings = DungeonProfitTrackerConfig()
    var data: MutableMap<String, DungeonProfitData> = mutableMapOf()
}

/** Kuudra Profit Tracker data (like IQ's KuudraProfitTracker): chest loot, keys, rerolls, runs. */
class KuudraProfitData {
    /** Item name -> amount / times (Crimson Essence with the pet / attribute bonus already added). */
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    /** Item name -> price id (Bazaar or auction id). */
    var itemIds: MutableMap<String, String> = mutableMapOf()
    /** Item name -> color code of its name. */
    var colors: MutableMap<String, String> = mutableMapOf()
    /** Key tier ("Infernal") -> keys used for paid chests (priced at display time). */
    var keys: MutableMap<String, Long> = mutableMapOf()
    var paidChests = 0L
    var freeChests = 0L
    /** Kismet Feather item rerolls / Wheel of Fate shard rerolls. */
    var rerolls = 0L
    var shardRerolls = 0L
    /** Runs that ended ("KUUDRA DOWN!" or "DEFEAT"), failed ones, time of all runs and the best completed one. */
    var runs = 0L
    var failedRuns = 0L
    var totalRunMillis = 0L
    var bestRunMillis = 0L
    /** Crimson Essence from chests (with bonus). */
    var essence = 0L
}

class KuudraProfitTrackerConfig {
    var enabled = false
    var priceSource = dev.ice.data.PriceData.Source.SELL_OFFER
    var showSession = true
    /** "Mage" (Enchanted Mycelium) or "Barbarian" (Enchanted Red Sand): material of the Kuudra keys. */
    var faction = "Mage"
    /** "Salvage" (Crimson Essence from salvaging) or "Auction" (lowest BIN) for Kuudra armor. */
    var armorValue = "Salvage"
    /** Kuudra pet bonus to Crimson Essence (0..20 %). */
    var petBonus = 20
    /** Lava Leech / Komodo / Tiamat shard bonus in tenths of a percent (0..156 = 0..15.6 %). */
    var attributeBonusTenths = 0
}

/** File "ICE/Profit Trackers/kuudra.json". */
/** Fishing Profit Tracker data of one island (like SkyHanni FishingProfitTracker). */
class FishingProfitData {
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    /** Item name -> its price id. */
    var itemIds: MutableMap<String, String> = mutableMapOf()
    /** Coins fished up ("GOOD CATCH! You caught 36,064 Coins!"). */
    var coins = 0L
    /** Coins for killing sea creatures (purse gain while fishing, like SkyHanni's Mob Kill Coins). */
    var mobCoins = 0L
    /** Sea creature name -> times caught (double hook = 2). */
    var mobs: MutableMap<String, Long> = mutableMapOf()
    /** Seconds spent fishing (for profit per hour). */
    var seconds = 0L
    /** Sea creatures and treasures caught. */
    var catches = 0L
}

class FishingProfitTrackerConfig {
    var enabled = false
    var showHud = true
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var showSession = false
    var maxItemLines = 8
    /** Island shown in /profit when not fishing. */
    var selectedIsland = "Backwater Bayou"
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 160)
    }
}

/** Crystal Nucleus Profit Tracker data (like SkyHanni CrystalNucleusTracker). */
class CrystalNucleusData {
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    var itemIds: MutableMap<String, String> = mutableMapOf()
    var runs = 0L
}

class CrystalNucleusTrackerConfig {
    var enabled = false
    var showHud = true
    /** HUD only in the Crystal Nucleus area (else anywhere in the Crystal Hollows). */
    var onlyInNucleus = true
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var showSession = false
    var maxItemLines = 8
    /** What you give Professor Robot per run: "Robot Parts" (6 parts) or "Precursor Apparatus". */
    var professorUsage = "Robot Parts"
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 160)
    }
}

class CrystalNucleusTrackerFile {
    var settings = CrystalNucleusTrackerConfig()
    var data: MutableMap<String, CrystalNucleusData> = mutableMapOf()
}

class FishingTrackerFile {
    var settings = FishingProfitTrackerConfig()
    var data: MutableMap<String, MutableMap<String, FishingProfitData>> = mutableMapOf()
}

class KuudraTrackerFile {
    var settings = KuudraProfitTrackerConfig()
    var data: MutableMap<String, KuudraProfitData> = mutableMapOf()
}

/** Corpse Profit Tracker data (SkyHanni CorpseTracker): loot, corpses per type, keys saved by Resourceful. */
class CorpseProfitData {
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    var itemIds: MutableMap<String, String> = mutableMapOf()
    var corpses: MutableMap<String, Long> = mutableMapOf()
    var keysSaved: MutableMap<String, Long> = mutableMapOf()
}

class CorpseProfitTrackerConfig {
    var enabled = false
    /** Chat line with the profit of each looted corpse ("Umber Corpse: +1.2M"). */
    var profitInChat = false
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var showSession = false
}

/** File "ICE/Profit Trackers/corpses.json". */
class CorpseTrackerFile {
    var settings = CorpseProfitTrackerConfig()
    var data: MutableMap<String, CorpseProfitData> = mutableMapOf()
}

/** Slayer Profit Tracker data of one slayer type (SkyHanni SlayerProfitTracker.Data). */
class SlayerProfitData {
    var items: MutableMap<String, TrackedItem> = mutableMapOf()
    var itemIds: MutableMap<String, String> = mutableMapOf()
    /** Mob kill coins. */
    var coins = 0L
    /** Coins paid to start quests (incl. auto-slayer from the bank). */
    var spawnCost = 0L
    var bosses = 0L
}

class SlayerProfitTrackerConfig {
    var enabled = false
    var showHud = true
    var priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    var showSession = false
    var maxItemLines = 8
    /** Slayer shown in /profit when no quest is active. */
    var selectedType = "Revenant"
    var position = DEFAULT_POSITION.copy()

    companion object {
        val DEFAULT_POSITION = Position(5, 120)
    }
}

/** File "ICE/Profit Trackers/slayers.json": settings + profile -> slayer type -> data. */
class SlayerTrackerFile {
    var settings = SlayerProfitTrackerConfig()
    var data: MutableMap<String, MutableMap<String, SlayerProfitData>> = mutableMapOf()
}

class ProfitTrackersConfig {
    /** Small item icons in the profit tracker HUDs (the /profit menu always has them). */
    var hudIcons = true
    var dungeons = DungeonProfitTrackerConfig()
    var slayers = SlayerProfitTrackerConfig()
    var corpses = CorpseProfitTrackerConfig()
    var experiments = ExperimentsTrackerConfig()
    var pests = PestProfitTrackerConfig()
    var kuudra = KuudraProfitTrackerConfig()
    var fishing = FishingProfitTrackerConfig()
    var nucleus = CrystalNucleusTrackerConfig()
}

/** Saved Garden data (like SkyHanni's profile storage): plot names per SkyBlock profile, id -> name. */
class GardenStorage {
    var plotNames: MutableMap<String, MutableMap<Int, String>> = mutableMapOf()
    /** Greenhouse plots per profile (plot ids), read from the "Configure Plots" menu like SkyHanni. */
    var greenhousePlots: MutableMap<String, MutableSet<Int>> = mutableMapOf()
    /** Visitor slots per profile (5..10), learned from the "Visitors: (n/max)" tab line. */
    var visitorCapacity: MutableMap<String, Int> = mutableMapOf()
    /** Active sprays per profile: plot name -> spray. */
    var sprays: MutableMap<String, MutableMap<String, SprayEntry>> = mutableMapOf()
    /** Shortest pest cooldown (ms) of the last cycles, for "Keep lowest cooldown". */
    var pestCooldownHistory: MutableList<Long> = mutableListOf()
    /** Pest Profit Tracker totals per profile (saved in "Profit Trackers/pests.json"). */
    @Transient
    var pestProfit: MutableMap<String, PestProfitData> = mutableMapOf()
}

/** File "ICE/Profit Trackers/pests.json": Pest Profit Tracker settings + totals per profile. */
class PestsTrackerFile {
    var settings = PestProfitTrackerConfig()
    var data: MutableMap<String, PestProfitData> = mutableMapOf()
}

/**
 * Everything in "ICE/ice config.json", except the @Transient parts, which have their own files:
 * command keybinds -> "ICE/CommandKeybinds/keybinds.json", profit trackers -> "ICE/Profit Trackers/<tracker>.json".
 */
class ModConfig {
    /** The "Thanks for downloading ICE!" message was shown (only new users get it). */
    var welcomeShown = false
    var garden = GardenStorage()
    /** Experiments Profit Tracker totals per profile (saved in "Profit Trackers/experiments.json"). */
    @Transient
    var experimentsProfit: MutableMap<String, ExperimentsData> = mutableMapOf()
    /** Dungeon Profit Tracker totals per profile (saved in "Profit Trackers/dungeons.json"). */
    @Transient
    var dungeonProfit: MutableMap<String, DungeonProfitData> = mutableMapOf()
    /** Corpse Profit Tracker totals per profile (saved in "Profit Trackers/corpses.json"). */
    @Transient
    var corpseProfit: MutableMap<String, CorpseProfitData> = mutableMapOf()
    /** Kuudra Profit Tracker totals per profile (saved in "Profit Trackers/kuudra.json"). */
    @Transient
    var kuudraProfit: MutableMap<String, KuudraProfitData> = mutableMapOf()
    /** Crystal Nucleus Profit Tracker totals per profile (saved in "Profit Trackers/nucleus.json"). */
    @Transient
    var nucleusProfit: MutableMap<String, CrystalNucleusData> = mutableMapOf()
    /** Fishing Profit Tracker totals per profile and island (saved in "Profit Trackers/fishing.json"). */
    @Transient
    var fishingProfit: MutableMap<String, MutableMap<String, FishingProfitData>> = mutableMapOf()
    /** Slayer Profit Tracker totals per profile and slayer type (saved in "Profit Trackers/slayers.json"). */
    @Transient
    var slayerProfit: MutableMap<String, MutableMap<String, SlayerProfitData>> = mutableMapOf()
    @Transient
    var profitTrackers = ProfitTrackersConfig()
    var misc = MiscConfig()
    var pv = PvConfig()
    var foraging = ForagingConfig()
    var safari = FloorDropConfig()
    var hunting = FloorDropConfig()
    var safariFinders = SafariFindersConfig()
    var sounds = SoundsConfig()
    var waypoints = WaypointsConfig()
    var lasso = LassoConfig()
    var inventory = InventoryConfig()
    /** Sack contents per profile: item name -> item (read from the sack menus and "[Sacks]" messages). */
    var sacks: MutableMap<String, MutableMap<String, SackItem>> = mutableMapOf()
    var chatCommands = ChatCommandsConfig()
    /** Blocked Chat Commands players (saved in "Chat Commands/blocked.json"). */
    @Transient
    var blockedPlayers: MutableMap<String, String> = mutableMapOf()
    var experiments = ExperimentsConfig()
    var ui = UiConfig()
    var slayer = SlayerConfig()
    @Transient
    var commandKeybinds = CommandKeybindsConfig()
    var farming = FarmingConfig()
    var mining = MiningConfig()
    var dungeons = DungeonsConfig()
    var kuudra = KuudraConfig()
    var fishing = FishingConfig()
    var customHighlight = CustomHighlightConfig()
    /** Scatha Mining counters per profile. */
    var scathaStats: MutableMap<String, ScathaStats> = mutableMapOf()
}

object Config {
    /** A style an older config may have that this version doesn't (the removed "GLOW") reads as Outline. */
    private object HitboxStyleAdapter : com.google.gson.TypeAdapter<HitboxStyle>() {
        override fun write(out: com.google.gson.stream.JsonWriter, value: HitboxStyle?) {
            if (value == null) out.nullValue() else out.value(value.name)
        }

        override fun read(input: com.google.gson.stream.JsonReader): HitboxStyle {
            if (input.peek() == com.google.gson.stream.JsonToken.NULL) {
                input.nextNull()
                return HitboxStyle.OUTLINE
            }
            val name = input.nextString()
            return HitboxStyle.entries.firstOrNull { it.name == name } ?: HitboxStyle.OUTLINE
        }
    }

    private val gson = GsonBuilder().setPrettyPrinting().registerTypeAdapter(HitboxStyle::class.java, HitboxStyleAdapter).create()

    private val configDir get() = FabricLoader.getInstance().configDir
    private val iceDir get() = configDir.resolve("ICE")
    private val mainFile get() = iceDir.resolve("ice config.json")
    private val keybindsFile get() = iceDir.resolve("CommandKeybinds").resolve("keybinds.json")
    private val blockedFile get() = iceDir.resolve("Chat Commands").resolve("blocked.json")
    private val pestsTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("pests.json")
    private val dungeonsTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("dungeons.json")
    private val experimentsTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("experiments.json")
    private val corpsesTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("corpses.json")
    private val slayersTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("slayers.json")
    private val kuudraTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("kuudra.json")
    private val fishingTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("fishing.json")
    private val nucleusTrackerFile get() = iceDir.resolve("Profit Trackers").resolve("nucleus.json")

    var data = ModConfig()
        private set

    val farming get() = data.farming
    val mining get() = data.mining
    val commandKeybinds get() = data.commandKeybinds
    val slayer get() = data.slayer
    val ui get() = data.ui
    val experiments get() = data.experiments
    val misc get() = data.misc
    val inventory: InventoryConfig get() = data.inventory
    val profitTrackers: ProfitTrackersConfig get() = data.profitTrackers ?: ProfitTrackersConfig().also { data.profitTrackers = it }
    val garden: GardenStorage get() = data.garden ?: GardenStorage().also { data.garden = it }

    fun load() {
        try {
            // Users from before the welcome message existed have a config without this field: not new
            val oldUser = runCatching { Files.exists(mainFile) && !Files.readString(mainFile).contains("\"welcomeShown\"") }.getOrDefault(false)
            data = readOr(mainFile, ModConfig::class.java) ?: ModConfig()
            if (oldUser) data.welcomeShown = true
            readOr(keybindsFile, CommandKeybindsConfig::class.java)?.let { data.commandKeybinds = it }
            readOr(dungeonsTrackerFile, DungeonTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.dungeons = it }
                file.data?.let { data.dungeonProfit = it }
            }
            readOr(experimentsTrackerFile, ExperimentsTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.experiments = it }
                file.data?.let { data.experimentsProfit = it }
            }
            readOr(blockedFile, BlockedPlayersFile::class.java)?.players?.let { data.blockedPlayers = it }
            readOr(slayersTrackerFile, SlayerTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.slayers = it }
                file.data?.let { data.slayerProfit = it }
            }
            readOr(corpsesTrackerFile, CorpseTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.corpses = it }
                file.data?.let { data.corpseProfit = it }
            }
            readOr(nucleusTrackerFile, CrystalNucleusTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.nucleus = it }
                file.data?.let { data.nucleusProfit = it }
            }
            readOr(fishingTrackerFile, FishingTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.fishing = it }
                file.data?.let { data.fishingProfit = it }
            }
            readOr(kuudraTrackerFile, KuudraTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.kuudra = it }
                file.data?.let { data.kuudraProfit = it }
            }
            readOr(pestsTrackerFile, PestsTrackerFile::class.java)?.let { file ->
                file.settings?.let { profitTrackers.pests = it }
                file.data?.let { garden.pestProfit = it }
            }
        } catch (e: Exception) {
            System.err.println("[ICE] Failed to read config, using defaults: $e")
            data = ModConfig()
        }
        fixNulls()
        save()
    }

    private fun <T> readOr(path: java.nio.file.Path, type: Class<T>): T? = try {
        if (Files.exists(path)) gson.fromJson(Files.readString(path), type) else null
    } catch (e: Exception) {
        System.err.println("[ICE] Failed to read $path: $e")
        null
    }

    /** Gson can leave missing objects null even for non-null Kotlin types. */
    @Suppress("SENSELESS_COMPARISON")
    private fun fixNulls() {
        if (data.pv == null) data.pv = PvConfig()
        if (data.pv.workerUrl == null) data.pv.workerUrl = ""
        if (data.pv.token == null) data.pv.token = ""
        if (data.waypoints == null) data.waypoints = WaypointsConfig()
        data.waypoints.let { w ->
            if (w.style == null) w.style = HitboxStyle.FILLED_OUTLINE
            if (w.color == null) w.color = CustomColor(0xCC55FF55.toInt())
            if (w.groups == null) w.groups = mutableListOf()
            w.groups.removeIf { it == null }
            for (g in w.groups) {
                if (g.name == null) g.name = "Group"
                if (g.island == null) g.island = ""
                if (g.waypoints == null) g.waypoints = mutableListOf()
                g.waypoints.removeIf { it == null }
                g.waypoints.forEach { if (it.name == null) it.name = "" }
            }
        }
        data.customHighlight.rules.forEach { if (it.soundId == null) it.soundId = "default" }
        if (data.sounds == null) data.sounds = SoundsConfig()
        if (data.sounds.library == null) data.sounds.library = mutableListOf()
        if (data.sounds.selected == null) data.sounds.selected = mutableMapOf()
        data.sounds.library.removeIf { it == null || it.id.isNullOrBlank() }
        for (e in data.sounds.library) {
            if (e.name == null) e.name = ""
            if (e.type == null) e.type = "file"
            if (e.file == null) e.file = ""
            if (e.gameId == null) e.gameId = ""
        }
        if (data.dungeons.requeue == null) data.dungeons.requeue = RequeueConfig()
        if (data.kuudra.requeue == null) data.kuudra.requeue = RequeueConfig()
        data.dungeons.requeue.delay = data.dungeons.requeue.delay.coerceIn(0, 5)
        data.kuudra.requeue.delay = data.kuudra.requeue.delay.coerceIn(0, 5)
        // "Keep lowest cooldown" was removed from the menu: off for everyone
        data.farming.pestCooldown.keepLowestCooldown = false
        if (data.misc.ubik == null) data.misc.ubik = UbikCubeConfig()
        if (data.misc.ubik.position == null) data.misc.ubik.position = UbikCubeConfig.DEFAULT_POSITION.copy()
        if (data.misc.ubikEnd == null) data.misc.ubikEnd = mutableMapOf()
        if (data.misc.ubikAlerted == null) data.misc.ubikAlerted = mutableMapOf()
        if (data.misc.deployable == null) data.misc.deployable = DeployableConfig()
        if (data.misc.deployable.position == null) data.misc.deployable.position = DeployableConfig.DEFAULT_POSITION.copy()
        if (data.misc.chatNotify == null) data.misc.chatNotify = ChatNotifyConfig()
        if (data.misc.chatNotify.entries == null) data.misc.chatNotify.entries = mutableListOf()
        data.misc.chatNotify.entries.removeIf { it == null }
        for (e in data.misc.chatNotify.entries) {
            if (e.message == null) e.message = ""
            if (e.notification == null) e.notification = ""
            if (e.color == null) e.color = CustomColor(0xCC55FF55.toInt())
            if (e.islands == null) e.islands = mutableListOf()
            if (e.soundId == null) e.soundId = "default"
        }
        if (data.mining.structureFinder == null) data.mining.structureFinder = StructureFinderConfig()
        if (data.commandKeybinds == null) data.commandKeybinds = CommandKeybindsConfig()
        if (data.profitTrackers == null) data.profitTrackers = ProfitTrackersConfig()
        if (data.garden == null) data.garden = GardenStorage()
        if (data.garden.pestProfit == null) data.garden.pestProfit = mutableMapOf()
        if (data.garden.sprays == null) data.garden.sprays = mutableMapOf()
        if (data.garden.greenhousePlots == null) data.garden.greenhousePlots = mutableMapOf()
        if (data.ui.style == null) data.ui.style = "DEFAULT"
        if (data.ui.lastSections == null) data.ui.lastSections = mutableMapOf()
        if (data.mining.corpseHighlight == null) data.mining.corpseHighlight = CorpseHighlightConfig()
        if (data.mining.corpseHighlight.lapisColor == null) data.mining.corpseHighlight.lapisColor = CustomColor(0xFF3F76E4.toInt())
        if (data.mining.corpseHighlight.tungstenColor == null) data.mining.corpseHighlight.tungstenColor = CustomColor(0xFFC8C8C8.toInt())
        if (data.mining.corpseHighlight.umberColor == null) data.mining.corpseHighlight.umberColor = CustomColor(0xFFD2782D.toInt())
        if (data.misc.trapper == null) data.misc.trapper = TrapperConfig()
        if (data.foraging == null) data.foraging = ForagingConfig()
        if (data.foraging.beacon == null) data.foraging.beacon = BeaconSolverConfig()
        if (data.safariFinders == null) data.safariFinders = SafariFindersConfig()
        data.safariFinders.let { f ->
            if (f.bee == null) f.bee = HitboxSetting(0xCCFFCC00.toInt())
            if (f.duplico == null) f.duplico = HitboxSetting(0xCCAA55FF.toInt())
            if (f.sparklingText == null) f.sparklingText = "SPARKLING CRITTER!"
            if (f.sparklingColor == null) f.sparklingColor = CustomColor(0xFFFFD700.toInt())
            if (f.hideyho == null) f.hideyho = HitboxSetting(0xCC55FFFF.toInt())
            if (f.hideyhoFindColor == null) f.hideyhoFindColor = CustomColor(0xCCFF5555.toInt())
            if (f.rockmite == null) f.rockmite = HitboxSetting(0xCCFFAA00.toInt())
            if (f.shards == null) f.shards = SafariShardsConfig()
            if (f.shards.position == null) f.shards.position = SafariShardsConfig.DEFAULT_POSITION.copy()
        }
        if (data.lasso == null) data.lasso = LassoConfig()
        if (data.lasso.color == null) data.lasso.color = CustomColor(0xFF55FF55.toInt())
        if (data.lasso.position == null) data.lasso.position = LassoConfig.DEFAULT_POSITION.copy()
        if (data.safari == null) data.safari = FloorDropConfig()
        if (data.safari.highlight == null) data.safari.highlight = HitboxSetting(0xCCFFD700.toInt())
        if (data.hunting == null) data.hunting = FloorDropConfig()
        if (data.hunting.highlight == null) data.hunting.highlight = HitboxSetting(0xCCFFD700.toInt())
        if (data.safari.hideon == null) data.safari.hideon = HitboxSetting(0xCCFF55FF.toInt())
        if (data.hunting.hideon == null) data.hunting.hideon = HitboxSetting(0xCCFF55FF.toInt())
        if (data.misc.meowWord == null) data.misc.meowWord = "meow"
        if (data.foraging.treeGiftHidden == null) data.foraging.treeGiftHidden = mutableMapOf()
        if (data.misc.trapper.highlight == null) data.misc.trapper.highlight = HitboxSetting(0xCC55FF55.toInt())
        if (data.mining.corpseHighlight.style == null) data.mining.corpseHighlight.style = HitboxStyle.FILLED_OUTLINE
        if (data.inventory == null) data.inventory = InventoryConfig()
        if (data.inventory.sackDisplay == null) data.inventory.sackDisplay = SackDisplayConfig()
        if (data.inventory.sackDisplay.position == null) data.inventory.sackDisplay.position = SackDisplayConfig.DEFAULT_POSITION.copy()
        if (!data.misc.cosmeticsDefaultOn) { data.misc.cosmetics = true; data.misc.cosmeticsDefaultOn = true }
        if (data.misc.cosmeticsUrl == null) data.misc.cosmeticsUrl = dev.ice.features.Cosmetics.DEFAULT_URL
        if (data.dungeons.sectionDoneText == null) data.dungeons.sectionDoneText = DungeonsConfig.DEFAULT_SECTION_DONE
        data.inventory.apply {
            if (activePet == null) activePet = ActivePetConfig()
            if (activePet.color == null) activePet.color = ActivePetConfig().color
            if (itemRarity == null) itemRarity = ItemRarityConfig()
            if (itemRarity.style == null) itemRarity.style = ItemRarityStyle.FILLED
            if (inventorySearch == null) inventorySearch = InventorySearchConfig()
            if (inventorySearch.highlightColor == null) inventorySearch.highlightColor = InventorySearchConfig().highlightColor
            if (priceTooltip == null) priceTooltip = PriceTooltipConfig()
            if (enchantColors == null) enchantColors = EnchantColorsConfig()
            val ec = EnchantColorsConfig()
            if (enchantColors.maxColor == null) enchantColors.maxColor = ec.maxColor
            if (enchantColors.highColor == null) enchantColors.highColor = ec.highColor
            if (enchantColors.normalColor == null) enchantColors.normalColor = ec.normalColor
            if (enchantColors.badColor == null) enchantColors.badColor = ec.badColor
            if (enchantBookLabels == null) enchantBookLabels = EnchantBookLabelConfig()
        }
        if (data.inventory.huntingBox == null) data.inventory.huntingBox = HuntingBoxValueConfig()
        if (data.inventory.huntingBox.position == null) data.inventory.huntingBox.position = HuntingBoxValueConfig.DEFAULT_POSITION.copy()
        if (data.inventory.huntingBox.priceSource == null) data.inventory.huntingBox.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
        // Hunting Box Value has no NPC Sell any more
        if (data.inventory.huntingBox.priceSource == dev.ice.data.PriceData.Source.NPC) data.inventory.huntingBox.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
        if (data.inventory.sackDisplay.priceSource == null) data.inventory.sackDisplay.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
        if (data.sacks == null) data.sacks = mutableMapOf()
        if (data.farming.blockMouse == null) data.farming.blockMouse = BlockMouseConfig()
        if (data.farming.dnaSolver == null) data.farming.dnaSolver = DnaSolverConfig()
        if (data.farming.mousemat == null) data.farming.mousemat = MousematConfig()
        @Suppress("SENSELESS_COMPARISON")
        if (data.farming.mousemat.angles == null) data.farming.mousemat.angles = mutableMapOf()
        if (data.farming.blockMouse.position == null) data.farming.blockMouse.position = BlockMouseConfig.DEFAULT_POSITION.copy()
        if (data.farming.visitorRewards == null) data.farming.visitorRewards = VisitorRewardsConfig()
        if (data.farming.visitorHud == null) data.farming.visitorHud = VisitorHudConfig()
        if (data.farming.visitorHud.position == null) data.farming.visitorHud.position = VisitorHudConfig.DEFAULT_POSITION.copy()
        if (data.garden.visitorCapacity == null) data.garden.visitorCapacity = mutableMapOf()
        if (data.farming.visitorRewards.items == null) data.farming.visitorRewards.items = dev.ice.data.VisitorRewards.defaults.toMutableSet()
        // Copper Dye is Brass Dye now (Garden Copper -> Brass)
        if (data.farming.visitorRewards.items.remove("Copper Dye")) data.farming.visitorRewards.items.add("Brass Dye")
        if (data.experimentsProfit == null) data.experimentsProfit = mutableMapOf()
        if (data.dungeonProfit == null) data.dungeonProfit = mutableMapOf()
        if (data.corpseProfit == null) data.corpseProfit = mutableMapOf()
        if (data.slayerProfit == null) data.slayerProfit = mutableMapOf()
        if (data.kuudraProfit == null) data.kuudraProfit = mutableMapOf()
        if (data.fishingProfit == null) data.fishingProfit = mutableMapOf()
        if (data.nucleusProfit == null) data.nucleusProfit = mutableMapOf()
        if (data.profitTrackers.nucleus == null) data.profitTrackers.nucleus = CrystalNucleusTrackerConfig()
        data.profitTrackers.nucleus.let {
            if (it.position == null) it.position = CrystalNucleusTrackerConfig.DEFAULT_POSITION.copy()
            @Suppress("SENSELESS_COMPARISON") if (it.priceSource == null) it.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
            @Suppress("SENSELESS_COMPARISON") if (it.professorUsage == null) it.professorUsage = "Robot Parts"
        }
        if (data.profitTrackers.fishing == null) data.profitTrackers.fishing = FishingProfitTrackerConfig()
        data.profitTrackers.fishing.let {
            if (it.position == null) it.position = FishingProfitTrackerConfig.DEFAULT_POSITION.copy()
            @Suppress("SENSELESS_COMPARISON") if (it.priceSource == null) it.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
            @Suppress("SENSELESS_COMPARISON") if (it.selectedIsland == null) it.selectedIsland = "Backwater Bayou"
        }
        if (data.profitTrackers.kuudra == null) data.profitTrackers.kuudra = KuudraProfitTrackerConfig()
        data.profitTrackers.kuudra.let {
            if (it.priceSource != dev.ice.data.PriceData.Source.SELL_OFFER && it.priceSource != dev.ice.data.PriceData.Source.INSTANT_SELL) it.priceSource = dev.ice.data.PriceData.Source.SELL_OFFER
            @Suppress("SENSELESS_COMPARISON")
            if (it.faction == null || it.faction !in listOf("Mage", "Barbarian")) it.faction = "Mage"
            @Suppress("SENSELESS_COMPARISON")
            if (it.armorValue == null || it.armorValue !in listOf("Salvage", "Auction")) it.armorValue = "Salvage"
            it.petBonus = it.petBonus.coerceIn(0, 20)
            it.attributeBonusTenths = it.attributeBonusTenths.coerceIn(0, 156)
        }
        if (data.blockedPlayers == null) data.blockedPlayers = mutableMapOf()
        if (data.chatCommands == null) data.chatCommands = ChatCommandsConfig()
        @Suppress("SENSELESS_COMPARISON")
        if (data.chatCommands.commands == null) data.chatCommands.commands = mutableMapOf()
        if (data.profitTrackers.slayers == null) data.profitTrackers.slayers = SlayerProfitTrackerConfig()
        data.profitTrackers.slayers.let {
            if (it.priceSource != dev.ice.data.PriceData.Source.SELL_OFFER && it.priceSource != dev.ice.data.PriceData.Source.INSTANT_SELL) it.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
            @Suppress("SENSELESS_COMPARISON")
            if (it.selectedType == null) it.selectedType = "Revenant"
            if (it.selectedType == "Riftstalker") it.selectedType = "Vampire"
        }
        if (data.profitTrackers.corpses == null) data.profitTrackers.corpses = CorpseProfitTrackerConfig()
        data.profitTrackers.corpses.let {
            if (it.priceSource != dev.ice.data.PriceData.Source.SELL_OFFER && it.priceSource != dev.ice.data.PriceData.Source.INSTANT_SELL) it.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
        }
        if (data.profitTrackers.dungeons == null) data.profitTrackers.dungeons = DungeonProfitTrackerConfig()
        data.profitTrackers.dungeons.let {
            @Suppress("SENSELESS_COMPARISON")
            if (it.kismetItems == null) it.kismetItems = mutableSetOf()
            if (it.priceSource != dev.ice.data.PriceData.Source.SELL_OFFER && it.priceSource != dev.ice.data.PriceData.Source.INSTANT_SELL) it.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
        }
        if (data.profitTrackers.experiments == null) data.profitTrackers.experiments = ExperimentsTrackerConfig()
        // Experiments: everything sells on the Bazaar -> only Sell Offer / Instant Sell
        data.profitTrackers.experiments.let {
            if (it.priceSource != dev.ice.data.PriceData.Source.SELL_OFFER && it.priceSource != dev.ice.data.PriceData.Source.INSTANT_SELL) it.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
        }
        if (data.slayer.slayers == null) data.slayer.slayers = SlayersConfig()
        if (data.mining.qol == null) data.mining.qol = MiningQolConfig()
        if (data.mining.scatha == null) data.mining.scatha = ScathaConfig()
        if (data.mining.scatha.position == null) data.mining.scatha.position = ScathaConfig.DEFAULT_POSITION.copy()
        @Suppress("SENSELESS_COMPARISON")
        if (data.mining.scatha.scathaAlertText == null) data.mining.scatha.scathaAlertText = ScathaConfig.DEFAULT_SCATHA_ALERT
        @Suppress("SENSELESS_COMPARISON")
        if (data.mining.scatha.abilityAlertText == null) data.mining.scatha.abilityAlertText = ScathaConfig.DEFAULT_ABILITY_ALERT
        if (data.scathaStats == null) data.scathaStats = mutableMapOf()
        if (data.dungeons == null) data.dungeons = DungeonsConfig()
        if (data.dungeons.leapMessage == null) data.dungeons.leapMessage = LeapMessageConfig()
        data.dungeons.leapMessage.let { l ->
            if (l.defaultMessage == null) l.defaultMessage = ""
            if (l.players == null) l.players = mutableListOf()
            l.players.removeIf { it == null }
            l.players.forEach { if (it.name == null) it.name = ""; if (it.uuid == null) it.uuid = ""; if (it.message == null) it.message = ""; if (it.note == null) it.note = "" }
        }
        if (data.dungeons.posMessages == null) data.dungeons.posMessages = PosMessagesConfig()
        if (data.dungeons.titles == null) data.dungeons.titles = DungeonTitlesConfig()
        if (data.dungeons.titles.position == null) data.dungeons.titles.position = Position(200, 70, 1.5f)
        if (data.dungeons.posMessages.messages == null) data.dungeons.posMessages.messages = mutableListOf()
        if (data.kuudra == null) data.kuudra = KuudraConfig()
        if (data.fishing == null) data.fishing = FishingConfig()
        if (data.customHighlight == null) data.customHighlight = CustomHighlightConfig()
        @Suppress("SENSELESS_COMPARISON") if (data.customHighlight.rules == null) data.customHighlight.rules = mutableListOf()
        data.customHighlight.rules.removeIf { @Suppress("SENSELESS_COMPARISON") (it == null) }
        data.customHighlight.rules.forEach {
            @Suppress("SENSELESS_COMPARISON") if (it.name == null) it.name = ""
            @Suppress("SENSELESS_COMPARISON") if (it.type == null) it.type = HighlightType.NAME
            @Suppress("SENSELESS_COMPARISON") if (it.text == null) it.text = ""
            @Suppress("SENSELESS_COMPARISON") if (it.maxHp == null) it.maxHp = ""
            @Suppress("SENSELESS_COMPARISON") if (it.islands == null) it.islands = mutableListOf()
            if (it.customColor == null) it.customColor = CustomColor(it.color)
            @Suppress("SENSELESS_COMPARISON") if (it.style == null) it.style = HitboxStyle.OUTLINE
            it.thickness = it.thickness.coerceIn(0.5, 4.0)
        }
        if (data.fishing.hotspot == null) data.fishing.hotspot = HotspotConfig()
        if (data.fishing.bait == null) data.fishing.bait = BaitConfig()
        if (data.fishing.bait.text == null) data.fishing.bait.text = BaitConfig.DEFAULT_TEXT
        if (data.fishing.bait.position == null) data.fishing.bait.position = BaitConfig.DEFAULT_POSITION.copy()
        if (data.fishing.seaCreatures == null) data.fishing.seaCreatures = SeaCreatureConfig()
        data.fishing.seaCreatures.let {
            @Suppress("SENSELESS_COMPARISON") if (it.alertList == null) it.alertList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.shareList == null) it.shareList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.hpList == null) it.hpList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.rareProgress == null) it.rareProgress = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.dropAlertList == null) it.dropAlertList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.dropShareList == null) it.dropShareList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.acceptPartyList == null) it.acceptPartyList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.dropAcceptPartyList == null) it.dropAcceptPartyList = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.dropProgress == null) it.dropProgress = mutableMapOf()
            @Suppress("SENSELESS_COMPARISON") if (it.hpPosition == null) it.hpPosition = SeaCreatureConfig.DEFAULT_HP_POSITION.copy()
        }
        @Suppress("SENSELESS_COMPARISON")
        if (data.fishing.hotspot.finderIslands == null) data.fishing.hotspot.finderIslands = mutableMapOf()
        if (data.fishing.hotspot.radius == null) data.fishing.hotspot.radius = HitboxSetting(0x80FF55FF.toInt())
        if (data.farming.events == null) data.farming.events = FarmingEventsConfig()
        if (data.farming.sprayonator == null) data.farming.sprayonator = SprayonatorConfig()
        // "Highest" was removed: an unknown saved value reads as null -> Instant Sell (the default)
        @Suppress("SENSELESS_COMPARISON")
        if (data.profitTrackers.pests.priceSource == null) data.profitTrackers.pests.priceSource = dev.ice.data.PriceData.Source.INSTANT_SELL
    }

    /** Time of the first unsaved change (0 = nothing to save). */
    @Volatile
    private var dirtySince = 0L

    /** Writes run one after another on their own thread (never on the game thread). */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "ICE-Config").apply { isDaemon = true }
    }

    /**
     * Marks the config as changed. It is written at most every 2 seconds ([tick]) instead of on every call:
     * trackers call this on every drop / kill, and each write is 5 files.
     */
    fun save() {
        if (dirtySince == 0L) dirtySince = System.currentTimeMillis()
    }

    /** Called every client tick: writes pending changes 2 s after the first one. */
    fun tick() {
        val since = dirtySince
        if (since != 0L && System.currentTimeMillis() - since >= 2_000) flush()
    }

    /** Game closing: write now and wait for it. */
    fun flushNow() {
        runCatching { flush()?.get(5, java.util.concurrent.TimeUnit.SECONDS) }
    }

    /** JSON is built on the game thread (no changes while it is read), files are written on the writer thread. */
    private fun flush(): java.util.concurrent.Future<*>? = dev.ice.utils.Perf.measure("config save (JSON)") { flushInner() }

    private fun flushInner(): java.util.concurrent.Future<*>? {
        dirtySince = 0L
        val files = try {
            val pests = PestsTrackerFile()
            pests.settings = profitTrackers.pests
            pests.data = garden.pestProfit
            val experiments = ExperimentsTrackerFile()
            experiments.settings = profitTrackers.experiments
            experiments.data = data.experimentsProfit
            val dungeons = DungeonTrackerFile()
            dungeons.settings = profitTrackers.dungeons
            dungeons.data = data.dungeonProfit
            val slayers = SlayerTrackerFile()
            slayers.settings = profitTrackers.slayers
            slayers.data = data.slayerProfit
            val corpses = CorpseTrackerFile()
            corpses.settings = profitTrackers.corpses
            corpses.data = data.corpseProfit
            val kuudra = KuudraTrackerFile()
            kuudra.settings = profitTrackers.kuudra
            kuudra.data = data.kuudraProfit
            val nucleus = CrystalNucleusTrackerFile()
            nucleus.settings = profitTrackers.nucleus
            nucleus.data = data.nucleusProfit
            val fishing = FishingTrackerFile()
            fishing.settings = profitTrackers.fishing
            fishing.data = data.fishingProfit
            listOf(
                mainFile to gson.toJson(data),
                keybindsFile to gson.toJson(data.commandKeybinds),
                pestsTrackerFile to gson.toJson(pests),
                experimentsTrackerFile to gson.toJson(experiments),
                dungeonsTrackerFile to gson.toJson(dungeons),
                corpsesTrackerFile to gson.toJson(corpses),
                slayersTrackerFile to gson.toJson(slayers),
                kuudraTrackerFile to gson.toJson(kuudra),
                fishingTrackerFile to gson.toJson(fishing),
                nucleusTrackerFile to gson.toJson(nucleus),
                blockedFile to gson.toJson(BlockedPlayersFile().also { it.players = data.blockedPlayers }),
            )
        } catch (e: Exception) {
            System.err.println("[ICE] Failed to save config: $e")
            return null
        }
        return writer.submit {
            for ((path, text) in files) {
                try {
                    write(path, text)
                } catch (e: Exception) {
                    System.err.println("[ICE] Failed to write $path: $e")
                }
            }
        }
    }

    /** Write to a temp file first, then replace: a crash while writing can't leave a broken config. */
    private fun write(path: java.nio.file.Path, text: String) {
        Files.createDirectories(path.parent)
        val temp = path.resolveSibling(path.fileName.toString() + ".tmp")
        Files.writeString(temp, text)
        try {
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
    }
}
