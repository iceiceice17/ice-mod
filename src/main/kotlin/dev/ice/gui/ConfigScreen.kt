package dev.ice.gui

import com.mojang.blaze3d.platform.InputConstants
import dev.ice.Ice.mc
import dev.ice.config.CommandKeybind
import dev.ice.config.Config
import dev.ice.data.PriceData
import dev.ice.config.CustomColor
import dev.ice.config.Keys
import dev.ice.config.WhenToShow
import dev.ice.data.Islands
import dev.ice.utils.KeyUtils
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * ICE settings menu: tabs on the left, collapsible sections on the right.
 * Widgets are drawn by hand (fill + text); the command field uses vanilla EditBox,
 * because in 26.3 (SDL3) text input only reaches a focused vanilla text field.
 */
class ConfigScreen(private val parent: Screen?) : Screen(Component.literal("ICE")) {

    // ---------- Option model ----------

    private sealed class Option {
        class Header(val text: String) : Option()
        /** Collapsible group inside a section; options after it (until the next group/section) belong to it. */
        /** Drop-down group: the next [size] options (-1 = everything up to the next section header). */
        class SubHeader(val text: String, val key: String, val size: Int = -1) : Option()
        /** [sound]: a small ♪ button in the row picks the sound of that alert. */
        class Toggle(val label: String, val get: () -> Boolean, val set: (Boolean) -> Unit, val sound: dev.ice.utils.Sounds.Alert? = null) : Option()
        class Choice<T>(val label: String, val values: List<T>, val name: (T) -> String, val get: () -> T, val set: (T) -> Unit) : Option()
        class Stepper(val label: String, val min: Int, val max: Int, val step: Int, val suffix: String, val get: () -> Int, val set: (Int) -> Unit) : Option()
        /** Slider (click or drag on the track), whole numbers from [min] to [max]. */
        class Slider(val label: String, val min: Int, val max: Int, val suffix: String, val get: () -> Int, val set: (Int) -> Unit, val format: ((Int) -> String)? = null) : Option()
        class Button(val label: String, val action: () -> Unit) : Option()
        class Info(val text: () -> String) : Option()
        class Keybind(val label: String, val get: () -> Int, val set: (Int) -> Unit) : Option()
        class CommandBind(val entry: CommandKeybind) : Option()
        /** One Custom Chat Notify rule as a two-line card. */
        class NotifyRule(val entry: dev.ice.config.ChatNotifyEntry) : Option()
        class RuleRow(val rule: dev.ice.config.HighlightRule) : Option()
        class ColorPick(val label: String, val color: () -> CustomColor) : Option()
        /** One row per hitbox: [label] ... [color] [gear] [switch]; only the gear opens its settings, only the switch toggles. */
        /** [label] ... [gear] [switch]: the gear opens [open], the switch toggles. */
        class GearToggle(val label: String, val get: () -> Boolean, val set: (Boolean) -> Unit, val sound: dev.ice.utils.Sounds.Alert? = null, val open: () -> Screen) : Option()
        class HitboxRow(
            val label: String,
            val sizable: Boolean,
            val setting: () -> dev.ice.config.HitboxSetting,
            /** Called when it gets turned on (turns off what it can't be used together with). */
            val onEnable: () -> Unit = {},
            /** Fixed colors (attunement): no color in the row, the gear shows them instead of a picker. */
            val fixedColors: List<Pair<String, Int>> = emptyList(),
        ) : Option()
        /** Text field for a whole number; values above max are set to max (and below min to min). */
        /** [key]: keeps the text box apart from another field with the same label. */
        class NumberField(val label: String, val min: Int, val max: Int, val get: () -> Int, val set: (Int) -> Unit, val key: String = label) : Option()
        /** Text with & color codes, a reset button (↺) puts [default] back. */
        /** [icon]: item drawn in front of the label (Squeaky Mousemat crops). */
        class TextField(val label: String, val default: String, val get: () -> String, val set: (String) -> Unit, val icon: net.minecraft.world.item.ItemStack? = null) : Option()
    }

    /** Options are rebuilt every frame so tabs with changing lists update immediately. */
    private class Tab(val name: String, val options: () -> List<Option>) {
        constructor(name: String, list: List<Option>) : this(name, { list })
    }

    private val tabs: List<Tab> = listOf(farmingTab(), miningTab(), fishingTab(), foragingTab(), safariTab(), huntingTab(), slayerTab(), dungeonsTab(), kuudraTab(), inventoryTab(), miscTab(), profitTrackersTab(), customHighlightTab(), customChatNotifyTab(), commandKeybindsTab(), orderedWaypointsTab())

    private fun pm() = Config.data.dungeons.posMessages

    private fun dungeonsTab(): Tab = Tab("Dungeons") {
        listOf(
            Option.Header("Dungeon QoL"),
            Option.Toggle("Rare drop hider", { Config.data.dungeons.hideRareDrops }, { Config.data.dungeons.hideRareDrops = it }),
            Option.Toggle("Hide boss messages", { Config.data.dungeons.hideBossMessages }, { Config.data.dungeons.hideBossMessages = it }),
            Option.Toggle("Blessing message hider", { Config.data.dungeons.hideBlessings }, { Config.data.dungeons.hideBlessings = it }),
            Option.GearToggle("Terminal message hider", { Config.data.dungeons.hideTerminalMessages }, { Config.data.dungeons.hideTerminalMessages = it }, sound = dev.ice.utils.Sounds.Alert.SECTION_DONE) {
                AlertTextScreen(this, "Section done alert", dev.ice.config.DungeonsConfig.DEFAULT_SECTION_DONE, { Config.data.dungeons.sectionDoneText }, { Config.data.dungeons.sectionDoneText = it })
            },
            Option.Toggle("Mute essence sound", { Config.data.dungeons.muteEssenceSound }, { Config.data.dungeons.muteEssenceSound = it }),
            Option.Info { "§eAlso mutes custom sounds that use the same sound." },
            Option.GearToggle("Custom Leap Message", { Config.data.dungeons.leapMessage.enabled }, { Config.data.dungeons.leapMessage.enabled = it }) {
                LeapMessageScreen(this)
            },

            Option.Header("Requeue"),
            Option.Toggle("Enabled", { Config.data.dungeons.requeue.enabled }, { Config.data.dungeons.requeue.enabled = it }),
            Option.Slider("Delay", 0, 5, "s", { Config.data.dungeons.requeue.delay }, { Config.data.dungeons.requeue.delay = it }),
            Option.Toggle("Disable on leave/kick", { Config.data.dungeons.requeue.disableOnLeave }, { Config.data.dungeons.requeue.disableOnLeave = it }),
            Option.Toggle("Alert", { Config.data.dungeons.requeue.alert }, { Config.data.dungeons.requeue.alert = it }),

            Option.Header("Dungeon Titles"),
            Option.GearToggle("Dungeon Titles", { Config.data.dungeons.titles.enabled }, { Config.data.dungeons.titles.enabled = it }) {
                ToggleListScreen(
                    this, "Dungeon Titles",
                    listOf(
                        ToggleListScreen.Toggle("Terminals stage", { Config.data.dungeons.titles.terminals }, { Config.data.dungeons.titles.terminals = it }),
                        ToggleListScreen.Toggle("Pos messages", { Config.data.dungeons.titles.posMessages }, { Config.data.dungeons.titles.posMessages = it }),
                        ToggleListScreen.Toggle("Melody", { Config.data.dungeons.titles.melody }, { Config.data.dungeons.titles.melody = it }),
                    ),
                )
            },

            Option.Header("Pos Messages"),
            Option.Toggle("Enabled", { pm().enabled }, { pm().enabled = it }),
            Option.Toggle("Only in dungeons", { pm().onlyDungeons }, { pm().onlyDungeons = it }),
            Option.Toggle("Show positions", { pm().showPositions }, { pm().showPositions = it }),
            Option.Slider("Cylinder height", 1, 50, "", { pm().heightTenths }, { pm().heightTenths = it }) { "%.1f".format(java.util.Locale.ROOT, it / 10.0) },
            Option.Toggle("Show message", { pm().showMessage }, { pm().showMessage = it }),
            Option.Slider("Message size", 1, 40, "", { pm().messageSizeTenths }, { pm().messageSizeTenths = it }) { "%.1f".format(java.util.Locale.ROOT, it / 10.0) },
        )
    }

    private fun sc() = Config.data.fishing.seaCreatures


    /** Searchable list of the rare drops (all on by default). */
    private fun dropList(heading: String, list: MutableMap<String, Boolean>) = ToggleListScreen(
        this, heading,
        dev.ice.features.RareDrops.all.map { d -> ToggleListScreen.Toggle(d.displayName, { list[d.name] ?: true }, { list[d.name] = it }) },
        searchable = true,
    )

    /** Searchable list of the rare sea creatures (Feesh's list; all on by default, Carrot King off for sharing). */
    private fun scList(heading: String, list: MutableMap<String, Boolean>, hp: Boolean = false, share: Boolean = false) = ToggleListScreen(
        this, heading,
        dev.ice.data.SeaCreatures.rare.map { c ->
            val default = !(share && c.name == "Carrot King")
            ToggleListScreen.Toggle(c.displayName, { list[c.name] ?: default }, { list[c.name] = it })
        } + (if (hp) dev.ice.data.SeaCreatures.HP_EXTRA.map { (name, color) ->
            ToggleListScreen.Toggle(color + name, { list[name] ?: true }, { list[name] = it })
        } else emptyList()),
        searchable = true,
    )

    private fun fishingTab(): Tab = Tab(
        "Fishing",
        listOf(
            Option.Header("Fishing QoL"),
            Option.Toggle("Compact SSC message", { sc().compactMessage }, { sc().compactMessage = it }),
            Option.Toggle("Hide SSC message", { sc().hideMessage }, { sc().hideMessage = it }),
            Option.GearToggle("Sea Creature HP", { sc().hpHud }, { sc().hpHud = it }) { scList("Sea Creature HP", sc().hpList, hp = true) },
            Option.Toggle("Hide players near rare sea creatures", { sc().hidePlayers }, { sc().hidePlayers = it }),
            Option.Toggle("Hide Weather", { Config.data.fishing.hideWeather }, { Config.data.fishing.hideWeather = it }),
            Option.Toggle("Hide other players' bobbers", { Config.data.fishing.hideOtherBobbers }, { Config.data.fishing.hideOtherBobbers = it }),

            Option.Header("Sea Creatures"),
            Option.GearToggle("Rare SSC alert", { sc().rareAlert }, { sc().rareAlert = it }, sound = dev.ice.utils.Sounds.Alert.SEA_CREATURE) { scList("Rare SSC alert", sc().alertList) },
            Option.GearToggle("Accept share from party chat", { sc().acceptParty }, { sc().acceptParty = it }) { scList("Accept share from party chat", sc().acceptPartyList) },
            Option.GearToggle("Share to party chat", { sc().shareParty }, { sc().shareParty = it }) { scList("Share to party chat", sc().shareList, share = true) },
            Option.Toggle("Include cocooned", { sc().includeCocooned }, { sc().includeCocooned = it }),
            Option.Toggle("Alert Nessie in global chat", { sc().allChatNessie }, { sc().allChatNessie = it }),
            Option.Toggle("Alert Giant Isopod in global chat", { sc().allChatIsopod }, { sc().allChatIsopod = it }),
            Option.Toggle("Rare catch stats", { sc().rareStats }, { sc().rareStats = it }),

            Option.Header("Rare Drops"),
            Option.GearToggle("Rare drop alert", { sc().dropAlert }, { sc().dropAlert = it }, sound = dev.ice.utils.Sounds.Alert.RARE_DROP) { dropList("Rare drop alert", sc().dropAlertList) },
            Option.GearToggle("Accept drops from party chat", { sc().dropAcceptParty }, { sc().dropAcceptParty = it }) { dropList("Accept drops from party chat", sc().dropAcceptPartyList) },
            Option.GearToggle("Share to party chat", { sc().dropShare }, { sc().dropShare = it }) { dropList("Share drops to party chat", sc().dropShareList) },
            Option.Toggle("Rare drop stats", { sc().dropStats }, { sc().dropStats = it }),

            Option.Header("Bait"),
            Option.Toggle("Bait HUD", { Config.data.fishing.bait.hud }, { Config.data.fishing.bait.hud = it }),
            Option.GearToggle("Alert when bait runs out", { Config.data.fishing.bait.alert }, { Config.data.fishing.bait.alert = it }, sound = dev.ice.utils.Sounds.Alert.BAIT) {
                AlertTextScreen(this, "Bait alert", dev.ice.config.BaitConfig.DEFAULT_TEXT, { Config.data.fishing.bait.text }, { Config.data.fishing.bait.text = it })
            },
            Option.NumberField("Alert at (baits left)", 1, 1000, { Config.data.fishing.bait.threshold }, { Config.data.fishing.bait.threshold = it }, key = "bait/threshold"),

            Option.Header("HotSpot"),
            Option.GearToggle("HotSpot Finder", { Config.data.fishing.hotspot.finder }, { Config.data.fishing.hotspot.finder = it }) {
                ToggleListScreen(
                    this, "HotSpot Finder islands",
                    dev.ice.config.HotspotConfig.FINDER_ISLANDS.map { island ->
                        ToggleListScreen.Toggle(island, { Config.data.fishing.hotspot.finderIslands[island] ?: true }, { Config.data.fishing.hotspot.finderIslands[island] = it })
                    },
                )
            },
            Option.Toggle("Finder: title and sound", { Config.data.fishing.hotspot.finderTitle }, { Config.data.fishing.hotspot.finderTitle = it }, sound = dev.ice.utils.Sounds.Alert.HOTSPOT),
            Option.Toggle("Finder: waypoint", { Config.data.fishing.hotspot.waypoint }, { Config.data.fishing.hotspot.waypoint = it }),
            Option.HitboxRow("HotSpot Radius", false, { Config.data.fishing.hotspot.radius }),
            Option.Toggle("Radius color by perk", { Config.data.fishing.hotspot.colorByPerk }, { Config.data.fishing.hotspot.colorByPerk = it }),
            Option.Toggle("Auto share to party chat", { Config.data.fishing.hotspot.autoShare }, { Config.data.fishing.hotspot.autoShare = it }),
            Option.Toggle("Hide Fire Veil", { Config.data.fishing.hotspot.hideFireVeil }, { Config.data.fishing.hotspot.hideFireVeil = it }),
            Option.Toggle("Hide hotspot particles", { Config.data.fishing.hideHotspotParticles }, { Config.data.fishing.hideHotspotParticles = it }),
        ),
    )

    private fun kuudraTab(): Tab = Tab(
        "Kuudra",
        listOf(
            Option.Header("Requeue"),
            Option.Toggle("Enabled", { Config.data.kuudra.requeue.enabled }, { Config.data.kuudra.requeue.enabled = it }),
            Option.Slider("Delay", 0, 5, "s", { Config.data.kuudra.requeue.delay }, { Config.data.kuudra.requeue.delay = it }),
            Option.Toggle("Disable on leave/kick", { Config.data.kuudra.requeue.disableOnLeave }, { Config.data.kuudra.requeue.disableOnLeave = it }),
            Option.Toggle("Alert", { Config.data.kuudra.requeue.alert }, { Config.data.kuudra.requeue.alert = it }),
            Option.Header("Kuudra QoL"),
            Option.GearToggle("Useless message hider", { Config.data.kuudra.uselessMessageHider }, { Config.data.kuudra.uselessMessageHider = it }) {
                ToggleListScreen(
                    this, "Useless message hider",
                    listOf(
                        ToggleListScreen.Toggle("Elle messages", { Config.data.kuudra.hideElle }, { Config.data.kuudra.hideElle = it }),
                    ),
                )
            },
            Option.Header("Theme"),
            Option.Toggle("Desert", { Config.data.kuudra.desertTheme }, { Config.data.kuudra.desertTheme = it }),
        ),
    )

    private fun safariTab(): Tab {
        val f = Config.data.safariFinders
        val safari = Config.data.safari
        fun finder(heading: String, vararg items: FinderSettingsScreen.Item) = FinderSettingsScreen(this, heading, items.toList())
        return Tab(
            "Safari",
            listOf(
                Option.Header("Mob Finder"),
                Option.GearToggle("Sparkling Alert", { f.sparkling }, { f.sparkling = it }, sound = dev.ice.utils.Sounds.Alert.SPARKLING) {
                    finder(
                        "Sparkling Alert",
                        FinderSettingsScreen.Item.Text("Text", { f.sparklingText }, { f.sparklingText = it }),
                        FinderSettingsScreen.Item.Color("Color", { f.sparklingColor }),
                    )
                },
                Option.GearToggle("Hideon", { safari.hideon.enabled }, { safari.hideon.enabled = it }) {
                    finder(
                        "Hideon",
                        FinderSettingsScreen.Item.Color("Color", { safari.hideon.color }),
                        FinderSettingsScreen.Item.Style("Style", { safari.hideon }),
                    )
                },
                Option.GearToggle("Hideyho", { f.hideyho.enabled }, { f.hideyho.enabled = it }) {
                    finder(
                        "Hideyho",
                        FinderSettingsScreen.Item.Color("Color", { f.hideyho.color }),
                        FinderSettingsScreen.Item.Color("Color once he hides", { f.hideyhoFindColor }),
                        FinderSettingsScreen.Item.Style("Style", { f.hideyho }),
                    )
                },
                Option.GearToggle("Rockmite", { f.rockmite.enabled }, { f.rockmite.enabled = it }) {
                    finder(
                        "Rockmite",
                        FinderSettingsScreen.Item.Color("Color", { f.rockmite.color }),
                        FinderSettingsScreen.Item.Style("Style", { f.rockmite }),
                    )
                },
                Option.GearToggle("Honeybug", { f.bee.enabled }, { f.bee.enabled = it }) {
                    finder(
                        "Honeybug",
                        FinderSettingsScreen.Item.Color("Color", { f.bee.color }),
                        FinderSettingsScreen.Item.Style("Style", { f.bee }),
                    )
                },
                Option.GearToggle("Duplico", { f.duplico.enabled }, { f.duplico.enabled = it }) {
                    finder(
                        "Duplico",
                        FinderSettingsScreen.Item.Color("Color", { f.duplico.color }),
                        FinderSettingsScreen.Item.Style("Style", { f.duplico }),
                    )
                },
                Option.Header("Floor Drop highlight"),
                Option.HitboxRow("Floor Drop highlight", false, { safari.highlight }),
                Option.Header("Safari Shard Checklist"),
                Option.Toggle("Enabled", { f.shards.enabled }, { f.shards.enabled = it }),
                Option.Toggle("Party chat: \"[Biome] Done!\"", { f.shards.announceDone }, { f.shards.announceDone = it }),
                Option.Info { "§7Shards not caught yet in this lobby, per biome." },
            ),
        )
    }

    private fun huntingTab(): Tab = Tab(
        "Hunting",
        listOf(
            Option.Header("Floor Drop highlight"),
            Option.HitboxRow("Floor Drop highlight", false, { Config.data.hunting.highlight }),
            Option.Header("Hideon Highlight"),
            Option.HitboxRow("Hideon Highlight", false, { Config.data.hunting.hideon }),
            Option.Header("Lasso"),
            Option.Toggle("Lasso Display", { Config.data.lasso.display }, { Config.data.lasso.display = it }),
            Option.Toggle("Lasso Alert", { Config.data.lasso.alert }, { Config.data.lasso.alert = it }, sound = dev.ice.utils.Sounds.Alert.LASSO),
            Option.Toggle("Alert: title", { Config.data.lasso.notification }, { Config.data.lasso.notification = it }),
            Option.ColorPick("Alert: title color", { Config.data.lasso.color }),
            Option.Toggle("Alert: sound", { Config.data.lasso.sound }, { Config.data.lasso.sound = it }),
        ),
    )

    private fun foragingTab(): Tab = Tab(
        "Foraging",
        listOf(
            Option.Header("Foraging QoL"),
            Option.GearToggle("Tree Gifts hider", { Config.data.foraging.hideTreeGifts }, { Config.data.foraging.hideTreeGifts = it }) {
                ToggleListScreen(
                    this, "Tree Gifts hider (on = hidden)",
                    dev.ice.features.TreeGiftHider.parts.map { (key, label) ->
                        ToggleListScreen.Toggle(label, { dev.ice.features.TreeGiftHider.isHidden(key) }, { Config.data.foraging.treeGiftHidden[key] = it })
                    },
                )
            },
            Option.Header("Beacon Solver"),
            Option.Toggle("Enabled", { Config.data.foraging.beacon.enabled }, { Config.data.foraging.beacon.enabled = it }),
            Option.Toggle("Prevent over-clicking (Ctrl = bypass)", { Config.data.foraging.beacon.preventOverClicking }, { Config.data.foraging.beacon.preventOverClicking = it }),
            Option.Toggle("Alert when the beacon is ready", { Config.data.foraging.beacon.readyAlert }, { Config.data.foraging.beacon.readyAlert = it }, sound = dev.ice.utils.Sounds.Alert.BEACON),
        ),
    )

    private fun inventoryTab(): Tab {
        val sd = { Config.inventory.sackDisplay }
        val hb = { Config.inventory.huntingBox }
        val ap = { Config.inventory.activePet }
        val ir = { Config.inventory.itemRarity }
        val se = { Config.inventory.inventorySearch }
        val pt = { Config.inventory.priceTooltip }
        val ec = { Config.inventory.enchantColors }
        val bl = { Config.inventory.enchantBookLabels }
        return Tab(
            "Inventory",
            listOf(
                Option.Header("Highlight Active Pet"),
                Option.Toggle("Enabled", { ap().enabled }, { ap().enabled = it }),
                Option.ColorPick("Highlight color", { ap().color }),
                Option.Header("Item Rarity"),
                Option.Toggle("Enabled", { ir().enabled }, { ir().enabled = it }),
                Option.Toggle("Draw on Hotbar", { ir().drawOnHotbar }, { ir().drawOnHotbar = it }),
                Option.Choice("Rarity Style", dev.ice.config.ItemRarityStyle.entries.toList(), { it.displayName }, { ir().style }, { ir().style = it }),
                Option.NumberField("Rarity Opacity (%)", 10, 100, { ir().opacity }, { ir().opacity = it }),
                Option.Toggle("Hypixel colors", { ir().hypixelColors }, { ir().hypixelColors = it }),
                Option.Header("Inventory Search"),
                Option.Toggle("Enabled", { se().enabled }, { se().enabled = it }),
                Option.Toggle("Ignore Caps", { se().ignoreCaps }, { se().ignoreCaps = it }),
                Option.Toggle("Search Lore", { se().searchLore }, { se().searchLore = it }),
                Option.ColorPick("Highlight color", { se().highlightColor }),
                Option.Toggle("Keep the field open", { se().pinned }, { se().pinned = it }),
                Option.Header("Price Tooltip"),
                Option.Toggle("Enabled", { pt().enabled }, { pt().enabled = it }),
                Option.Toggle("NPC price", { pt().showNpc }, { pt().showNpc = it }),
                Option.Toggle("Lowest BIN", { pt().showLowestBin }, { pt().showLowestBin = it }),
                Option.Toggle("Bazaar buy order", { pt().showBazaarBuy }, { pt().showBazaarBuy = it }),
                Option.Toggle("Bazaar sell offer", { pt().showBazaarSell }, { pt().showBazaarSell = it }),
                Option.Header("Enchant Colors"),
                Option.Toggle("Enabled", { ec().enabled }, { ec().enabled = it }),
                Option.Toggle("Levels as Numbers", { ec().levelsAsNumbers }, { ec().levelsAsNumbers = it }),
                Option.Toggle("Bold Max Level", { ec().boldMaxLevel }, { ec().boldMaxLevel = it }),
                Option.ColorPick("Max Level Color", { ec().maxColor }),
                Option.ColorPick("High Level Color", { ec().highColor }),
                Option.ColorPick("Normal Level Color", { ec().normalColor }),
                Option.ColorPick("Bad Level Color", { ec().badColor }),
                Option.Header("Enchant Book Labels"),
                Option.Toggle("Enabled", { bl().enabled }, { bl().enabled = it }),
                Option.Toggle("Abbreviation", { bl().abbreviation }, { bl().abbreviation = it }),
                Option.Toggle("Level", { bl().showLevel }, { bl().showLevel = it }),
                Option.Header("Sack Display"),
                Option.Toggle("Enabled", { sd().enabled }, { sd().enabled = it }),
                Option.Info { "§7Shown next to an open sack. Click Price / Amount in the display to sort." },
                Option.Choice("Price source", PriceData.Source.entries.toList(), { it.displayName }, { sd().priceSource }, { sd().priceSource = it }),
                Option.NumberField("Item lines", 1, 60, { sd().maxItemLines }, { sd().maxItemLines = it }, key = "sack/lines"),
                Option.Header("Hunting Box Value"),
                Option.Toggle("Enabled", { hb().enabled }, { hb().enabled = it }),
                Option.Choice("Price source", PriceData.Source.entries.filter { it != PriceData.Source.NPC }, { it.displayName }, { hb().priceSource }, { hb().priceSource = it }),
                Option.NumberField("Item lines", 1, 60, { hb().maxItemLines }, { hb().maxItemLines = it }, key = "huntingbox/lines"),
            ),
        )
    }

    private fun miscTab(): Tab {
        val e = { Config.experiments }
        val candy = { Config.misc.petCandy }
        return Tab("Misc") {
            listOf(
                Option.Header("GUI"),
                Option.Choice("Style", Theme.Style.entries.toList(), { it.displayName }, { Theme.style }, { Config.ui.style = it.name }),
                Option.Choice("Layout", listOf(true, false), { if (it) "Columns" else "Classic" }, { Config.ui.columns }, { Config.ui.columns = it; scroll = 0 }),

                *(if (dev.ice.features.pv.PvApi.enabled) arrayOf(
                    Option.Header("Profile Viewer"),
                    Option.TextField("Worker URL", "", { Config.data.pv.workerUrl }, { Config.data.pv.workerUrl = it.trim() }),
                    Option.TextField("Token", "", { Config.data.pv.token }, { Config.data.pv.token = it.trim() }),
                ) else emptyArray()),

                Option.Header("Updates"),
                Option.Toggle("Check for updates", { Config.misc.checkUpdates }, { Config.misc.checkUpdates = it }),
                Option.Toggle("Install automatically", { Config.misc.autoInstallUpdates }, { Config.misc.autoInstallUpdates = it }),

                Option.Header("Cosmetics"),
                Option.GearToggle("Enabled", { Config.misc.cosmetics }, { Config.misc.cosmetics = it; if (it) dev.ice.features.Cosmetics.refresh() }) {
                    ToggleListScreen(
                        this, "Cosmetics",
                        listOf(
                            ToggleListScreen.Toggle("Custom model", { Config.misc.cosmeticsModel }, { Config.misc.cosmeticsModel = it }),
                            ToggleListScreen.Toggle("Hide my cosmetics", { Config.misc.cosmeticsHideOwn }, { Config.misc.cosmeticsHideOwn = it }),
                            ToggleListScreen.Toggle("Hide others' cosmetics", { Config.misc.cosmeticsHideOthers }, { Config.misc.cosmeticsHideOthers = it }),
                        ),
                    )
                },

                Option.Header("Sounds"),
                Option.Button("Open sounds menu (/ice sound)") { mc.gui.setScreen(SoundsScreen(this)) },

                Option.Header("Chat"),
                Option.Toggle("Hide Sack messages", { Config.misc.hideSackMessages }, { Config.misc.hideSackMessages = it }),
                Option.Toggle("Grandma wolf hider", { Config.misc.hideKillCombo }, { Config.misc.hideKillCombo = it }),
                Option.Toggle("Event message hider", { Config.misc.hideEventMessages }, { Config.misc.hideEventMessages = it }),
                Option.GearToggle("Tab Autocomplete", { Config.misc.tabComplete }, { Config.misc.tabComplete = it }) {
                    ToggleListScreen(
                        this, "Tab Autocomplete",
                        listOf(
                            ToggleListScreen.Toggle("/gfs - sack items", { Config.misc.tabCompleteGfs }, { Config.misc.tabCompleteGfs = it }),
                            ToggleListScreen.Toggle("/call - Abiphone contacts", { Config.misc.tabCompleteCall }, { Config.misc.tabCompleteCall = it }),
                        ),
                    )
                },
                Option.Toggle("Meow", { Config.misc.meow }, { Config.misc.meow = it }),
                Option.SubHeader("Meow settings", "Chat/Meow settings", size = 1),
                Option.TextField("Word", "meow", { Config.misc.meowWord }, { Config.misc.meowWord = it }),

                Option.Header("Chat Commands"),
                Option.Toggle("Party Commands", { Config.data.chatCommands.party }, { Config.data.chatCommands.party = it }, sound = dev.ice.utils.Sounds.Alert.CHAT_COMMANDS),
                Option.Toggle("Guild Commands", { Config.data.chatCommands.guild }, { Config.data.chatCommands.guild = it }),
                Option.Toggle("Private Commands", { Config.data.chatCommands.privateChat }, { Config.data.chatCommands.privateChat = it }),
                Option.Toggle("Co-op Commands", { Config.data.chatCommands.coop }, { Config.data.chatCommands.coop = it }),
                Option.NumberField("Delay (ms)", 0, 5000, { Config.data.chatCommands.delay }, { Config.data.chatCommands.delay = it }),
                Option.Toggle("Auto Confirm invite", { Config.data.chatCommands.autoConfirm }, { Config.data.chatCommands.autoConfirm = it }),
                Option.Button("Commands") {
                    mc.gui.setScreen(
                        ToggleListScreen(
                            this, "Chat Commands",
                            dev.ice.features.ChatCommands.commands.map { (key, label) ->
                                ToggleListScreen.Toggle(label, { Config.data.chatCommands.commands[key] ?: true }, { Config.data.chatCommands.commands[key] = it })
                            },
                        ),
                    )
                },
                Option.Info { "§7!block <name> / !unblock <name> (only yours): ignore a player's commands. ${Config.data.blockedPlayers.size} blocked." },

                Option.Header("Experimentation Table"),
                Option.Toggle("Enabled", { e().addonsEnabled }, { e().addonsEnabled = it }),
                Option.Toggle("Highlight next click", { e().highlightNextClick }, { e().highlightNextClick = it }),
                Option.Toggle("Prevent misclicks", { e().preventMisclicks }, { e().preventMisclicks = it }),
                Option.Toggle("Ultrasequencer order numbers", { e().showUltrasequencerNumbers }, { e().showUltrasequencerNumbers = it }),
                Option.Toggle("Superpairs: keep revealed items visible", { e().superpairsKeepVisible }, { e().superpairsKeepVisible = it }),

                Option.Header("Trapper Solver"),
                Option.HitboxRow("Mob highlight", false, { Config.misc.trapper.highlight }),
                Option.Toggle("Mob Dead Warning", { Config.misc.trapper.mobDeadWarning }, { Config.misc.trapper.mobDeadWarning = it }, sound = dev.ice.utils.Sounds.Alert.TRAPPER),
                Option.Toggle("Better quest accept", { Config.misc.trapper.betterAccept }, { Config.misc.trapper.betterAccept = it }),

                Option.Header("Carrot Candy Used"),
                Option.Toggle("Enabled", { candy().enabled }, { candy().enabled = it }),

                Option.Header("Ubik's Cube (Split or Steal)"),
                Option.Toggle("Enabled", { Config.misc.ubik.enabled }, { Config.misc.ubik.enabled = it }),
                Option.Toggle("Chat + sound when ready", { Config.misc.ubik.alert }, { Config.misc.ubik.alert = it }, sound = dev.ice.utils.Sounds.Alert.UBIK),
                Option.Toggle("Only show when ready", { Config.misc.ubik.onlyWhenReady }, { Config.misc.ubik.onlyWhenReady = it }),

                Option.Header("Hide Nametags Through Walls"),
                Option.Toggle("Enabled", { Config.misc.hideNametagsThroughWalls }, { Config.misc.hideNametagsThroughWalls = it }),

                Option.Header("Deployable HUD"),
                Option.GearToggle("Enabled", { Config.misc.deployable.enabled }, { Config.misc.deployable.enabled = it }) {
                    val d = Config.misc.deployable
                    ToggleListScreen(
                        this, "Deployable HUD",
                        listOf(
                            ToggleListScreen.Toggle("Power Orbs", { d.showFlux }, { d.showFlux = it }),
                            ToggleListScreen.Toggle("Lanterns", { d.showLanterns }, { d.showLanterns = it }),
                            ToggleListScreen.Toggle("Umberella", { d.showUmbrella }, { d.showUmbrella = it }),
                            ToggleListScreen.Toggle("Flares", { d.showFlares }, { d.showFlares = it }),
                            ToggleListScreen.Toggle("Black Hole", { d.showBlackHole }, { d.showBlackHole = it }),
                            ToggleListScreen.Toggle("Only the highest tier", { d.highestTierOnly }, { d.highestTierOnly = it }),
                        ),
                    )
                },
            )
        }
    }

    private fun farmingTab(): Tab {
        val ff = { Config.farming.farmingFortune }
        val pd = { Config.farming.pestDisplay }
        val pc = { Config.farming.pestCooldown }
        val sp = { Config.farming.sprayonator }
        val wp = { Config.farming.warps }
        return Tab(
            "Farming",
            listOf(
                Option.Header("Garden Keybinds"),
                Option.Keybind("Warp to Garden spawn", { wp().homeHotkey }, { wp().homeHotkey = it }),
                Option.Keybind("Set Garden spawn", { wp().sethomeHotkey }, { wp().sethomeHotkey = it }),
                Option.Keybind("Teleport to Barn", { wp().barnHotkey }, { wp().barnHotkey = it }),
                Option.SubHeader("Farming keybinds", "Garden Keybinds/Farming keybinds", size = 9),
                Option.Info { "§7Open /desk -> Configure Plots once so greenhouses are detected." },
                Option.Keybind("Attack", { wp().attack }, { wp().attack = it }),
                Option.Keybind("Use item", { wp().useItem }, { wp().useItem = it }),
                Option.Keybind("Move left", { wp().left }, { wp().left = it }),
                Option.Keybind("Move right", { wp().right }, { wp().right = it }),
                Option.Keybind("Move forward", { wp().forward }, { wp().forward = it }),
                Option.Keybind("Move back", { wp().back }, { wp().back = it }),
                Option.Keybind("Jump", { wp().jump }, { wp().jump = it }),
                Option.Keybind("Sneak", { wp().sneak }, { wp().sneak = it }),

                Option.Header("Farming QoL"),
                Option.Toggle("Hide Rain", { Config.farming.hideGardenRain }, { Config.farming.hideGardenRain = it }),
                Option.Toggle("Hide Feast Chef Ted's messages", { Config.farming.hideFeastChef }, { Config.farming.hideFeastChef = it }),
                Option.Toggle("Mute Crop Breaking", { Config.farming.muteCropBreak.enabled }, { Config.farming.muteCropBreak.enabled = it }),
                Option.Info { "§cNot working with client-side CACTUS!!!" },
                Option.Toggle("Replace toolkit icons with crops", { Config.farming.replaceToolkitIcons }, { Config.farming.replaceToolkitIcons = it }),
                Option.Toggle("Block mouse", { Config.farming.blockMouse.enabled }, { Config.farming.blockMouse.enabled = it }),
                Option.Info { "§7Open /desk -> Configure Plots once so greenhouses are detected." },

                Option.Header("Visitor"),
                Option.Toggle("Visitor HUD", { Config.farming.visitorHud.enabled }, { Config.farming.visitorHud.enabled = it }),
                Option.Toggle("Show names", { Config.farming.visitorHud.showNames }, { Config.farming.visitorHud.showNames = it }),
                Option.Toggle("Show next visitor timer", { Config.farming.visitorHud.showTimer }, { Config.farming.visitorHud.showTimer = it }),
                Option.Toggle("Time while farming (3x faster)", { Config.farming.visitorHud.farmingEstimate }, { Config.farming.visitorHud.farmingEstimate = it }),
                Option.GearToggle("Block Refusing Visitor Rewards", { Config.farming.visitorRewards.blockRefusing }, { Config.farming.visitorRewards.blockRefusing = it }) {
                    KismetScreen(this, "Visitor Rewards", dev.ice.data.VisitorRewards.blocks) { Config.farming.visitorRewards.items }
                },
                Option.Toggle("Block Refusing cheap Brass", { Config.farming.visitorRewards.blockCheapBrass }, { Config.farming.visitorRewards.blockCheapBrass = it }),
                Option.NumberField("Coins per Brass", 1, 50_000, { Config.farming.visitorRewards.coinsPerBrass }, { Config.farming.visitorRewards.coinsPerBrass = it }, key = "visitor/brass"),

                Option.Header("Events"),
                Option.Toggle("Jacob's Contest", { Config.farming.events.jacob }, { Config.farming.events.jacob = it }),
                Option.Toggle("Harvest Feast", { Config.farming.events.harvestFeast }, { Config.farming.events.harvestFeast = it }),
                Option.Toggle("Show outside Garden", { Config.farming.events.showOutsideGarden }, { Config.farming.events.showOutsideGarden = it }),
                Option.Toggle("Warn before Jacob's Contest", { Config.farming.events.contestWarning }, { Config.farming.events.contestWarning = it }, sound = dev.ice.utils.Sounds.Alert.CONTEST),
                Option.NumberField("Warn before (seconds)", 10, 600, { Config.farming.events.contestWarningTime }, { Config.farming.events.contestWarningTime = it }, key = "events/warn"),

                Option.Header("Farming Fortune Display"),
                Option.Toggle("Enabled", { ff().enabled }, { ff().enabled = it }),
                Option.Toggle("Only with farming tool", { ff().onlyWithFarmingTool }, { ff().onlyWithFarmingTool = it }),
                Option.Toggle("Compact format", { ff().compactFormat }, { ff().compactFormat = it }),
                Option.Toggle("Show pest bonus fortune", { ff().showPestBonusFortune }, { ff().showPestBonusFortune = it }),
                Option.Toggle("Hide missing fortune warnings", { ff().hideMissingFortuneWarnings }, { ff().hideMissingFortuneWarnings = it }),
                Option.Toggle("Bonus expired: chat message", { ff().bonusFortuneChat }, { ff().bonusFortuneChat = it }),
                Option.Toggle("Bonus expired: title and sound", { ff().bonusFortuneTitle }, { ff().bonusFortuneTitle = it }, sound = dev.ice.utils.Sounds.Alert.FORTUNE_BUFF),

                Option.Header("Pest Display"),
                Option.Toggle("Enabled", { pd().enabled }, { pd().enabled = it }),
                Option.Choice("When to show", WhenToShow.entries.toList(), { it.displayName }, { pd().whenToShow }, { pd().whenToShow = it }),
                Option.Toggle("Show HUD", { pd().showHud }, { pd().showHud = it }),
                Option.Toggle("Highlight infested plots", { pd().highlightPlots }, { pd().highlightPlots = it }),
                Option.Toggle("Pest spawn title", { pd().spawnTitle }, { pd().spawnTitle = it }),

                Option.Header("Pest Cooldown"),
                Option.Toggle("Enabled", { pc().enabled }, { pc().enabled = it }),
                Option.SubHeader("Pest Spawn Display", "Pest Cooldown/Pest Spawn Display", size = 3),
                Option.Toggle("Line: last pest spawned", { pc().showLastSpawn }, { pc().showLastSpawn = it }),
                Option.Toggle("Line: pest cooldown", { pc().showCooldown }, { pc().showCooldown = it }),
                Option.Toggle("Line: average spawn time", { pc().showAverage }, { pc().showAverage = it }),
                Option.Toggle("Only with farming tool", { pc().onlyWithFarmingTool }, { pc().onlyWithFarmingTool = it }),
                Option.Toggle("Warn when pests can spawn", { pc().cooldownOverWarning }, { pc().cooldownOverWarning = it }, sound = dev.ice.utils.Sounds.Alert.PEST_COOLDOWN),
                Option.NumberField("Warn before (seconds)", 0, 10, { pc().cooldownWarningTime }, { pc().cooldownWarningTime = it }, key = "pestcd/warn"),
                Option.Toggle("Pest spawn time in chat", { pc().pestSpawnChatMessage }, { pc().pestSpawnChatMessage = it }),
                Option.Toggle("Custom Pest Cooldown", { pc().customCooldown }, { pc().customCooldown = it }),
                Option.Stepper("Custom cooldown time", 75, 300, 5, "s", { pc().customCooldownTime }, { pc().customCooldownTime = it }),
                Option.Stepper("Custom cooldown time (Finnegan)", 75, 300, 5, "s", { pc().customCooldownTimeFinnegan }, { pc().customCooldownTimeFinnegan = it }),
                Option.Toggle("Force Finnegan perk", { pc().forceFinnegan }, { pc().forceFinnegan = it }),
                Option.Info {
                    val e = dev.ice.data.ElectionData
                    when {
                        !e.known -> "§7Pest Eradicator: §eloading mayor data..."
                        e.isPerkActive("Pest Eradicator") -> "§7Pest Eradicator: §aactive §7(Finnegan time is used)"
                        else -> "§7Pest Eradicator: §cnot active §7(mayor ${e.mayorName ?: "?"}" + (e.ministerName?.let { ", minister $it" } ?: "") + ")"
                    }
                },

                Option.Header("Sprayonator Cooldown"),
                Option.Toggle("Enabled", { sp().enabled }, { sp().enabled = it }),
                Option.Toggle("Show all sprayed plots", { sp().showAllPlots }, { sp().showAllPlots = it }),
                Option.Toggle("Hide when plot is not sprayed", { sp().hideWhenNotSprayed }, { sp().hideWhenNotSprayed = it }),
                Option.Toggle("Alert when spray expires", { sp().expireAlert }, { sp().expireAlert = it }, sound = dev.ice.utils.Sounds.Alert.SPRAY),

                Option.Header("Squeaky Mousemat Helper"),
                Option.Toggle("Enabled", { Config.farming.mousemat.enabled }, { Config.farming.mousemat.enabled = it }),
                Option.Info { "§7Yaw and pitch per crop (\"yaw pitch\"); click a crop in the Squeaky Mousemat sign to fill it in." },
            ) + dev.ice.config.MousematConfig.CROPS.map { crop ->
                Option.TextField(crop, dev.ice.config.MousematConfig.DEFAULTS.getValue(crop),
                    { Config.farming.mousemat.angles[crop] ?: dev.ice.config.MousematConfig.DEFAULTS.getValue(crop) },
                    { Config.farming.mousemat.angles[crop] = it }, dev.ice.utils.ItemIcons.vanilla(crop))
            } + listOf(

                Option.Header("DNA Analyzer Solver"),
                Option.Toggle("Enabled", { Config.farming.dnaSolver.enabled }, { Config.farming.dnaSolver.enabled = it }),
                Option.Toggle("Block close button", { Config.farming.dnaSolver.blockClose }, { Config.farming.dnaSolver.blockClose = it }),
                Option.Toggle("Hide tooltips", { Config.farming.dnaSolver.hideTooltips }, { Config.farming.dnaSolver.hideTooltips = it }),
            ),
        )
    }

    private fun miningTab(): Tab {
        val ca = { Config.mining.corpseAnnounce }
        val sc = { Config.mining.scatha }
        return Tab(
            "Mining",
            listOf(
                Option.Header("Mining QoL"),
                Option.Toggle("Pity not counting warning", { Config.mining.qol.pityWarning }, { Config.mining.qol.pityWarning = it }, sound = dev.ice.utils.Sounds.Alert.PITY),
                Option.Toggle("Mute Organ Donor", { Config.mining.qol.muteOrganDonor }, { Config.mining.qol.muteOrganDonor = it }),

                Option.Header("Crystal Nucleus"),
                Option.Toggle("Metal Detector Solver", { Config.mining.metalDetector }, { Config.mining.metalDetector = it }, sound = dev.ice.utils.Sounds.Alert.METAL_DETECTOR),

                Option.Header("Structure Finder"),
                Option.Toggle("Enabled", { Config.mining.structureFinder.enabled }, { Config.mining.structureFinder.enabled = it }),
                Option.Toggle("Auto mark on entry", { Config.mining.structureFinder.autoMark }, { Config.mining.structureFinder.autoMark = it }),

                Option.Header("Scatha Mining"),
                Option.GearToggle("HUD", { sc().hud }, { sc().hud = it }) {
                    ToggleListScreen(
                        this, "Scatha Mining HUD",
                        listOf(
                            ToggleListScreen.Toggle("Pets (Rare / Epic / Legendary)", { sc().showPets }, { sc().showPets = it }),
                            ToggleListScreen.Toggle("Scatha kills", { sc().showScathas }, { sc().showScathas = it }),
                            ToggleListScreen.Toggle("Worm kills", { sc().showWorms }, { sc().showWorms = it }),
                            ToggleListScreen.Toggle("Since last pet", { sc().showSinceLastPet }, { sc().showSinceLastPet = it }),
                            ToggleListScreen.Toggle("Tunnel Vision (effect / cooldown)", { sc().showTunnelVision }, { sc().showTunnelVision = it }),
                        ),
                    )
                },
                Option.GearToggle("Scatha spawn alert", { sc().scathaSpawnAlert }, { sc().scathaSpawnAlert = it }, sound = dev.ice.utils.Sounds.Alert.SCATHA) {
                    AlertTextScreen(this, "Scatha spawn alert", dev.ice.config.ScathaConfig.DEFAULT_SCATHA_ALERT, { sc().scathaAlertText }, { sc().scathaAlertText = it })
                },
                Option.GearToggle("Tunnel Vision ready alert", { sc().abilityReadyAlert }, { sc().abilityReadyAlert = it }) {
                    AlertTextScreen(this, "Tunnel Vision ready alert", dev.ice.config.ScathaConfig.DEFAULT_ABILITY_ALERT, { sc().abilityAlertText }, { sc().abilityAlertText = it })
                },
                Option.Toggle("Scatha kills to pet drop in chat", { Config.mining.scatha.petDropMessage }, { Config.mining.scatha.petDropMessage = it }),

                Option.Header("Mineshaft Announce"),
                Option.GearToggle("Announce mineshaft in party chat", { ca().enabled }, { ca().enabled = it }) {
                    ToggleListScreen(
                        this, "Mineshaft Announce",
                        listOf(
                            ToggleListScreen.Toggle("Send party transfer message (!pt)", { ca().partyTransfer }, { ca().partyTransfer = it }),
                            ToggleListScreen.Toggle("Show mineshaft name", { ca().showName }, { ca().showName = it }),
                            ToggleListScreen.Toggle("Show corpse types", { ca().showTypes }, { ca().showTypes = it }),
                        ),
                    )
                },
                Option.Toggle("Only when in a party", { ca().onlyInParty }, { ca().onlyInParty = it }),
                Option.Toggle("Also show in my chat", { ca().localMessage }, { ca().localMessage = it }),

                Option.Header("Corpse Highlight"),
                Option.Toggle("Enabled", { Config.mining.corpseHighlight.enabled }, { Config.mining.corpseHighlight.enabled = it }),
                Option.Choice("Style", dev.ice.config.HitboxStyle.entries, { it.displayName }, { Config.mining.corpseHighlight.style }, { Config.mining.corpseHighlight.style = it }),
                Option.Choice("Box", listOf(false, true), { if (it) "Armor stand" else "Cube" }, { Config.mining.corpseHighlight.armorStandBox }, { Config.mining.corpseHighlight.armorStandBox = it }),
                Option.ColorPick("Lapis color", { Config.mining.corpseHighlight.lapisColor }),
                Option.ColorPick("Tungsten color", { Config.mining.corpseHighlight.tungstenColor }),
                Option.ColorPick("Umber color", { Config.mining.corpseHighlight.umberColor }),
            ),
        )
    }

    private fun slayerTab(): Tab {
        val h = { Config.slayer.highlight }
        val sl = { Config.slayer.slayers }
        fun hitbox(label: String, sizable: Boolean = true, onEnable: () -> Unit = {}, setting: () -> dev.ice.config.HitboxSetting): List<Option> =
            listOf<Option>(Option.HitboxRow(label, sizable, setting, onEnable = onEnable))
        fun boss(
            title: String,
            settings: () -> dev.ice.config.SlayerBossSettings,
            hasMinis: Boolean = true,
            onBossEnable: () -> Unit = {},
            extra: List<Option> = emptyList(),
        ) =
            listOf<Option>(
                Option.Header(title),
                Option.Toggle("Enabled", { settings().enabled }, { settings().enabled = it }),
            ) + hitbox("Boss hitbox", onEnable = onBossEnable) { settings().ownBoss } +
                (if (hasMinis) hitbox("Miniboss hitboxes") { settings().minibosses } else emptyList()) + extra

        // Phase / attunement colors replace the custom hitboxes (and the other way round)
        val offAttunement = { sl().attunement.enabled = false }
        val attunementColors = listOf(
            "§8ASHEN" to 0xCC000000.toInt(), "§fSPIRIT" to 0xCCFFFFFF.toInt(),
            "§bCRYSTAL" to 0xCC55FFFF.toInt(), "§eAURIC" to 0xCCFFFF55.toInt(),
        )

        // Rebuilt every frame: the phase color rows show only while that option is on
        return Tab("Slayer") {
            listOf<Option>(
                Option.Header("Slayers QoL"),
                Option.Toggle("Fix Ghast Sounds (Crimson Isle)", { h().muteGhastSounds }, { h().muteGhastSounds = it }),
                Option.Toggle("Hide daggers message", { sl().hideDaggerMessages }, { sl().hideDaggerMessages = it }),
                Option.Toggle("Boss spawn alert", { sl().spawnAlert }, { sl().spawnAlert = it }, sound = dev.ice.utils.Sounds.Alert.SLAYER),
                Option.Toggle("Spawn time", { sl().spawnTime }, { sl().spawnTime = it }),
                Option.Toggle("Kill time", { sl().killTime }, { sl().killTime = it }),
                Option.GearToggle("Maddox Hider", { sl().maddoxHider }, { sl().maddoxHider = it }) {
                    ToggleListScreen(
                        this, "Maddox Hider (on = hidden)",
                        dev.ice.features.MaddoxHider.messages.map { m ->
                            ToggleListScreen.Toggle(m.label, { dev.ice.features.MaddoxHider.isHidden(m.key) }, { sl().maddoxHidden[m.key] = it })
                        },
                    )
                },
                Option.GearToggle("Cocoon warning: slayer boss", { sl().cocoonBoss }, { sl().cocoonBoss = it }) {
                    AlertTextScreen(this, "Cocoon warning: slayer boss", dev.ice.config.SlayersConfig.DEFAULT_COCOON_BOSS, { sl().cocoonBossText }, { sl().cocoonBossText = it })
                },
                Option.GearToggle("Cocoon warning: slayer miniboss", { sl().cocoonMiniboss }, { sl().cocoonMiniboss = it }) {
                    AlertTextScreen(this, "Cocoon warning: slayer miniboss", dev.ice.config.SlayersConfig.DEFAULT_COCOON_MINIBOSS, { sl().cocoonMinibossText }, { sl().cocoonMinibossText = it })
                },
            ) +
                boss("Revenant Horror", { sl().revenant }) +
                boss("Tarantula Broodfather", { sl().tarantula }, extra = hitbox("Egg sac hitboxes", sizable = false) { sl().eggSacs }) +
                boss(
                    "Sven Packmaster", { sl().sven },
                    extra = listOf<Option>(
                        Option.SubHeader("T5 Solver", "Sven Packmaster/T5 Solver"),
                        Option.Toggle("Enabled", { sl().t5Solver }, { sl().t5Solver = it }),
                        Option.Toggle("Hide wrong wolves", { sl().hideWrongWolves }, { sl().hideWrongWolves = it }),
                    ),
                ) +
                boss(
                    "Voidgloom Seraph", { sl().voidgloom },
                    extra = hitbox("Beacon hitbox", sizable = false) { sl().beacon },
                ) +
                boss(
                    "Inferno Demonlord", { sl().inferno }, onBossEnable = offAttunement,
                    extra = listOf<Option>(
                        Option.HitboxRow(
                            "Attunement colors", true, { sl().attunement }, fixedColors = attunementColors,
                            onEnable = {
                                sl().inferno.ownBoss.enabled = false
                                sl().quazii.enabled = false
                                sl().typhoeus.enabled = false
                            },
                        ),
                        Option.Toggle("Fire Pillar timer + alert", { sl().firePillar }, { sl().firePillar = it }),
                        Option.SubHeader("Demons", "Inferno Demonlord/Demons"),
                    ) +
                        hitbox("Quazii (skeleton)", onEnable = offAttunement) { sl().quazii } +
                        hitbox("Typhoeus (piglin)", onEnable = offAttunement) { sl().typhoeus },
                ) +
                boss("Riftstalker Bloodfiend", { sl().vampire }, hasMinis = false)
        }
    }

    private fun profitTrackersTab(): Tab {
        val pp = { Config.profitTrackers.pests }
        val ep = { Config.profitTrackers.experiments }
        val dp = { Config.profitTrackers.dungeons }
        val kp = { Config.profitTrackers.kuudra }
        return Tab(
            "Profit Trackers",
            listOf(
                Option.Header("General"),
                Option.Toggle("Item icons in HUD", { Config.profitTrackers.hudIcons }, { Config.profitTrackers.hudIcons = it }),

                Option.Header("Pests"),
                Option.Toggle("Enabled", { pp().enabled }, { pp().enabled = it }),
                Option.Choice("Price source", PriceData.Source.entries.toList(), { it.displayName }, { pp().priceSource }, { pp().priceSource = it }),
                Option.Toggle("Only with vacuum/sprayonator or after a kill", { pp().onlyWhenRelevant }, { pp().onlyWhenRelevant = it }),
                Option.NumberField("Time displayed after a kill (seconds)", 1, 30, { pp().timeDisplayed }, { pp().timeDisplayed = it }),
                Option.Toggle("Hide while farming", { pp().hideWhileFarming }, { pp().hideWhileFarming = it }),
                Option.NumberField("Item lines", 1, 15, { pp().maxItemLines }, { pp().maxItemLines = it }, key = "pp/lines"),

                Option.Header("Fishing"),
                Option.Toggle("Enabled", { Config.profitTrackers.fishing.enabled }, { Config.profitTrackers.fishing.enabled = it }),
                Option.Toggle("Show HUD while fishing", { Config.profitTrackers.fishing.showHud }, { Config.profitTrackers.fishing.showHud = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { Config.profitTrackers.fishing.priceSource }, { Config.profitTrackers.fishing.priceSource = it }),
                Option.NumberField("Item lines", 1, 15, { Config.profitTrackers.fishing.maxItemLines }, { Config.profitTrackers.fishing.maxItemLines = it }),

                Option.Header("Crystal Nucleus"),
                Option.Toggle("Enabled", { Config.profitTrackers.nucleus.enabled }, { Config.profitTrackers.nucleus.enabled = it }),
                Option.Toggle("Show HUD", { Config.profitTrackers.nucleus.showHud }, { Config.profitTrackers.nucleus.showHud = it }),
                Option.Toggle("HUD only in the Crystal Nucleus", { Config.profitTrackers.nucleus.onlyInNucleus }, { Config.profitTrackers.nucleus.onlyInNucleus = it }),
                Option.Choice("Professor Robot", dev.ice.features.CrystalNucleusTracker.usages, { it }, { Config.profitTrackers.nucleus.professorUsage }, { Config.profitTrackers.nucleus.professorUsage = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { Config.profitTrackers.nucleus.priceSource }, { Config.profitTrackers.nucleus.priceSource = it }),
                Option.NumberField("Item lines", 1, 15, { Config.profitTrackers.nucleus.maxItemLines }, { Config.profitTrackers.nucleus.maxItemLines = it }),

                Option.Header("Slayers"),
                Option.Toggle("Enabled", { Config.profitTrackers.slayers.enabled }, { Config.profitTrackers.slayers.enabled = it }),
                Option.Toggle("Show HUD during a slayer quest", { Config.profitTrackers.slayers.showHud }, { Config.profitTrackers.slayers.showHud = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { Config.profitTrackers.slayers.priceSource }, { Config.profitTrackers.slayers.priceSource = it }),
                Option.Info { "§7Slayer main drops (Revenant Flesh, Null Sphere...) go to your sacks and count only with Sack Notifications on in /settings." },
                Option.NumberField("Item lines", 1, 15, { Config.profitTrackers.slayers.maxItemLines }, { Config.profitTrackers.slayers.maxItemLines = it }, key = "slayers/lines"),

                Option.Header("Experiments"),
                Option.Toggle("Enabled", { ep().enabled }, { ep().enabled = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { ep().priceSource }, { ep().priceSource = it }),
                Option.NumberField("Item lines", 1, 15, { ep().maxItemLines }, { ep().maxItemLines = it }, key = "ep/lines"),

                Option.Header("Dungeons"),
                Option.Toggle("Enabled", { dp().enabled }, { dp().enabled = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { dp().priceSource }, { dp().priceSource = it }),
                Option.GearToggle("Block Kismet Feather", { dp().blockKismet }, { dp().blockKismet = it }) { KismetScreen(this) },
                Option.Slider("Wither Essence shard bonus", 0, 13, "%", { dp().witherEssenceBonus }, { dp().witherEssenceBonus = it }),
                Option.Slider("Undead Essence shard bonus", 0, 13, "%", { dp().undeadEssenceBonus }, { dp().undeadEssenceBonus = it }),

                Option.Header("Kuudra"),
                Option.Toggle("Enabled", { kp().enabled }, { kp().enabled = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { kp().priceSource }, { kp().priceSource = it }),
                Option.Choice("Crimson Isle faction", listOf("Mage", "Barbarian"), { it }, { kp().faction }, { kp().faction = it }),
                Option.Choice("Armor value", listOf("Salvage", "Auction"), { it }, { kp().armorValue }, { kp().armorValue = it }),
                Option.Slider("Kuudra pet bonus", 0, 20, "%", { kp().petBonus }, { kp().petBonus = it }),
                // Tenths of a percent: Lava Leech, Komodo and Tiamat shards give up to 15.6%
                Option.Slider("Attribute bonus (shards)", 0, 156, "%", { kp().attributeBonusTenths }, { kp().attributeBonusTenths = it }) { "%.1f%%".format(java.util.Locale.ROOT, it / 10.0) },

                Option.Header("Corpses"),
                Option.Toggle("Enabled", { Config.profitTrackers.corpses.enabled }, { Config.profitTrackers.corpses.enabled = it }),
                Option.Toggle("Profit of each corpse in chat", { Config.profitTrackers.corpses.profitInChat }, { Config.profitTrackers.corpses.profitInChat = it }),
                Option.Choice("Price source", listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL), { it.displayName }, { Config.profitTrackers.corpses.priceSource }, { Config.profitTrackers.corpses.priceSource = it }),
            ),
        )
    }

    /** Custom Highlight: your rules ([name] [type] [on/off] [x], click = edit) and "+ Add new". */
    private fun customHighlightTab(): Tab = Tab("Custom Highlight") {
        val rules = Config.data.customHighlight.rules
        buildList {
            rules.forEach { add(Option.RuleRow(it)) }
            add(Option.Button("+ Add new") { mc.gui.setScreen(HighlightRuleScreen(this@ConfigScreen, null)) })
        }
    }

    private fun customChatNotifyTab(): Tab = Tab("Custom Chat Notify") {
        val entries = Config.misc.chatNotify.entries
        buildList {
            entries.forEach { add(Option.NotifyRule(it)) }
            add(
                Option.Button("+ Add new") {
                    entries.add(dev.ice.config.ChatNotifyEntry())
                    Config.save()
                },
            )
        }
    }

    private fun commandKeybindsTab(): Tab = Tab("CommandKeybinds") {
        val entries = Config.commandKeybinds.entries
        buildList {
            add(Option.Header("Command Keybinds"))
            entries.forEach { add(Option.CommandBind(it)) }
            add(
                Option.Button("+ Add new") {
                    entries.add(CommandKeybind())
                    Config.save()
                },
            )
        }
    }

    /** Result of the last waypoint import / export, shown under the buttons for a few seconds. */
    private var waypointStatus = ""
    private var waypointStatusAt = 0L
    private var waypointExportFormat = dev.ice.data.WaypointIO.Format.SKYBLOCKER

    private fun waypointSay(text: String) {
        waypointStatus = text
        waypointStatusAt = System.currentTimeMillis()
    }

    private fun orderedWaypointsTab(): Tab = Tab("Ordered Waypoints") {
        val wp = Config.data.waypoints
        buildList {
            add(Option.Header("Ordered Waypoints"))
            add(Option.Toggle("Enabled", { wp.enabled }, { wp.enabled = it }))
            add(Option.Toggle("Show line to the next point", { wp.showLine }, { wp.showLine = it }))
            add(Option.Toggle("Through walls", { wp.throughWalls }, { wp.throughWalls = it }))
            add(Option.Toggle("Show names", { wp.showNames }, { wp.showNames = it }))
            add(Option.Stepper("Reach radius", 1, 10, 1, " blocks", { wp.activationRadius }, { wp.activationRadius = it }))
            add(Option.Stepper("Line width", 1, 8, 1, "", { wp.tracerWidth }, { wp.tracerWidth = it }))
            add(Option.Choice("Style", dev.ice.config.HitboxStyle.entries, { it.displayName }, { wp.style }, { wp.style = it }))
            add(Option.ColorPick("New waypoint color", { wp.color }))
            add(Option.Header("Groups"))
            val island = dev.ice.data.SkyBlockData.currentIsland
            for (group in wp.groups.toList()) {
                val here = dev.ice.features.OrderedWaypoints.matchesIsland(group.island, island)
                val label = (if (group.enabled) "§f" else "§8") + group.name +
                    " §7· ${group.island.ifBlank { "every island" }} · ${group.waypoints.size} pts" +
                    (if (group.ordered) " · ordered" else "") + (if (here && group.enabled) " §a●" else "")
                add(Option.Button(label) { mc.gui.setScreen(WaypointGroupScreen(this@ConfigScreen, group)) })
            }
            add(
                Option.Button("+ New group") {
                    val group = dev.ice.features.OrderedWaypoints.createGroup("")
                    mc.gui.setScreen(WaypointGroupScreen(this@ConfigScreen, group))
                },
            )
            add(
                Option.Button("Import from clipboard") {
                    try {
                        val (groups, format) = dev.ice.data.WaypointIO.parse(mc.keyboardHandler.clipboard, island ?: "")
                        wp.groups.addAll(groups)
                        Config.save()
                        waypointSay("§aImported ${groups.size} group(s), ${groups.sumOf { it.waypoints.size }} waypoints (${format.label})")
                    } catch (e: dev.ice.data.WaypointIO.ImportException) {
                        waypointSay("§c${e.message}")
                    }
                },
            )
            add(
                Option.Button("Export all to clipboard") {
                    mc.keyboardHandler.setClipboard(dev.ice.data.WaypointIO.serialize(wp.groups, waypointExportFormat))
                    waypointSay("§aCopied ${wp.groups.size} group(s) to the clipboard")
                },
            )
            add(Option.Choice("Export format", dev.ice.data.WaypointIO.Format.entries, { it.label }, { waypointExportFormat }, { waypointExportFormat = it }))
            if (waypointStatus.isNotEmpty() && System.currentTimeMillis() - waypointStatusAt < 5000) add(Option.Info { waypointStatus })
        }
    }

    private val modVersion: String by lazy {
        net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("ice")
            .map { it.metadata.version.friendlyString }.orElse("?")
    }

    // ---------- State and layout ----------

    /** Opens on the tab you had open last time. */
    private var selectedTab = tabs.indexOfFirst { it.name == Config.ui.lastTab }.coerceAtLeast(0)
    private var scroll = 0
    private var contentHeight = 0

    /** What is waiting for a key/mouse press and where to write the result. */
    private var listeningId: Any? = null
    private var listeningSetter: ((Int) -> Unit)? = null

    /** Vanilla text fields for command keybinds (one per entry). */
    private val commandBoxes = LinkedHashMap<CommandKeybind, EditBox>()
    /** Custom Chat Notify: message / title text fields per rule. */
    private val notifyBoxes = java.util.IdentityHashMap<dev.ice.config.ChatNotifyEntry, Pair<EditBox, EditBox>>()
    private val numberBoxes = HashMap<String, EditBox>()
    private val textBoxes = HashMap<String, EditBox>()

    private fun textBox(option: Option.TextField): EditBox = textBoxes.getOrPut(option.label) {
        val box = EditBox(mc.font, 0, 0, 120, 14, Component.literal(option.label))
        box.setMaxLength(80)
        box.setValue(option.get())
        box.setResponder { text ->
            option.set(text)
            Config.save()
        }
        addWidget(box)
        box
    }
    private var updatingNumber = false

    private fun numberBox(option: Option.NumberField): EditBox = numberBoxes.getOrPut(option.key) {
        val box = EditBox(mc.font, 0, 0, 40, 14, Component.literal(option.label))
        box.setMaxLength(4)
        box.setValue(option.get().coerceIn(option.min, option.max).toString())
        box.setResponder { text ->
            if (updatingNumber) return@setResponder
            val digits = text.filter { it.isDigit() }
            if (digits.isEmpty()) return@setResponder
            val value = digits.toIntOrNull() ?: option.max
            // Below the minimum: kept while typing ("5" on the way to "50"), set to the minimum when the box loses focus
            if (value < option.min) return@setResponder
            val clamped = value.coerceIn(option.min, option.max)
            option.set(clamped)
            Config.save()
            if (clamped.toString() != text) {
                updatingNumber = true
                box.setValue(clamped.toString())
                updatingNumber = false
            }
        }
        addWidget(box)
        box
    }

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val clip: Boolean, val onClick: (button: Int) -> Unit)

    private val hitboxes = mutableListOf<Hitbox>()


    // ---------- Animations (short and smooth: 120-180 ms, ease-out) ----------

    private var tabSwitchedAt = 0L
    private var lastFrame = 0L
    /** Seconds since the last frame (capped, so a lag spike doesn't jump animations). */
    private var frameDt = 0f
    /** Selection box of the sidebar, slides to the selected tab. */
    private var markerY = Float.NaN
    /** Sidebar scroll (pixels) when the tabs don't fit above "Edit HUD". */
    private var tabScroll = 0
    private var maxTabScroll = 0
    /** Full height of each section (last frame), for the expand / collapse animation. */
    private val sectionHeights = HashMap<String, Int>()
    private var currentSection = ""
    /** Sub-group of the row being drawn: part of the switch animation key (two "Enabled" in one section). */
    private var currentSub = ""

    private fun easeOut(t: Float) = Anim.easeOut(t)


    private val openAnim = Anim.Open()

    /** Tab switch: 0 -> 1 in 160 ms (the options slide in from the right and fade in). */
    private val tabProgress get() = if (tabSwitchedAt == 0L) 1f else easeOut((System.currentTimeMillis() - tabSwitchedAt) / 160f)

    private var panelX = 0
    private var panelY = 0
    private var panelW = 0
    private var panelH = 0
    private val sidebarW = 104
    private val headerH = 22

    /** Columns layout: the middle column with the sections of the tab. */
    private val columns get() = Config.ui.columns
    private val sectionsW = 128
    /** Width of the sections column: grows into the free half when the settings column is closed. */
    private var middleW = 0
    private var sectionScroll = 0
    private var maxSectionScroll = 0
    private var sectionSwitchedAt = 0L

    /** Columns layout: the settings column is closed (only tabs + sections). */
    private var settingsClosed = false
    /** 0 = settings column closed, 1 = open (animated). */
    private var settingsFrac = 1f
    private var sectionMarkerY = Float.NaN
    /** Full window width (with the settings column). */
    private var fullW = 0

    /** The window is drawn at this scale; mouse positions are divided by it. */
    private val uiScale = 0.95f
    private val vw get() = (width / uiScale).toInt()
    private val vh get() = (height / uiScale).toInt()
    private fun scaled(e: MouseButtonEvent) = MouseButtonEvent(e.x() / uiScale, e.y() / uiScale, e.buttonInfo())

    private val contentX get() = panelX + sidebarW + middleW + 8
    private val contentY get() = panelY + headerH + 4
    private val contentW get() = fullW - sidebarW - middleW - 16
    /** Right edge of what is visible of the options (the column slides closed). */
    private val contentRight get() = minOf(contentX + contentW, panelX + panelW - 8)
    private val contentH get() = panelH - headerH - 8

    private fun layout() {
        fullW = (vw - 20).coerceAtMost(if (columns) 620 else 480)
        val target = if (columns && settingsClosed) 0f else 1f
        settingsFrac = easeOut(Anim.value("config/settingsColumn", target, 200f))
        // Closed: tabs + a wider sections column, at least half of the settings column wide
        val openMiddle = sectionsW + 1
        val extra = (fullW - sidebarW - openMiddle) / 2
        middleW = if (columns) openMiddle + (extra * (1f - settingsFrac)).toInt() else 0
        panelW = if (columns) sidebarW + openMiddle + extra + ((fullW - sidebarW - openMiddle - extra) * settingsFrac).toInt() else fullW
        panelH = (vh - 20).coerceAtMost(300)
        panelX = (vw - panelW) / 2
        panelY = (vh - panelH) / 2
    }

    private fun isExpanded(section: String) = section in Config.ui.expandedSections

    private fun toggleSection(section: String) {
        val list = Config.ui.expandedSections
        if (!list.remove(section)) list.add(section)
        Config.save()
    }

    private fun startListening(id: Any, setter: (Int) -> Unit) {
        setFocused(null)
        listeningId = id
        listeningSetter = setter
    }

    private fun finishListening(code: Int) {
        listeningSetter?.invoke(code)
        listeningId = null
        listeningSetter = null
        Config.save()
    }

    override fun init() {
        super.init()
        // Screen clears its widgets on (re)init; text fields are recreated on demand
        commandBoxes.clear()
        notifyBoxes.clear()
        numberBoxes.clear()
        textBoxes.clear()
    }

    private fun commandBox(entry: CommandKeybind): EditBox = commandBoxes.getOrPut(entry) {
        val box = EditBox(mc.font, 0, 0, 100, 14, Component.literal("Command"))
        box.setMaxLength(100)
        box.setValue(entry.command)
        box.setResponder { entry.command = it }
        addWidget(box)
        box
    }

    private fun removeCommandBox(entry: CommandKeybind) {
        commandBoxes.remove(entry)?.let {
            if (focused === it) setFocused(null)
            removeWidget(it)
        }
    }

    // ---------- Colors ----------

    private val colSidebar get() = Theme.SIDEBAR
    private val colAccent get() = Theme.ACCENT
    private val colRow get() = Theme.ROW
    private val colRowHover get() = Theme.ROW_HOVER
    private val colControl get() = Theme.CONTROL
    private val colControlHover get() = Theme.CONTROL_HOVER
    private val colOff get() = Theme.SWITCH_OFF
    private val colText get() = Theme.TEXT

    // ---------- Rendering ----------

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        // Transparent style: the game behind is blurred (the dimming stays the same in every style)
        if (Theme.blur) runCatching { extractBlurredBackground(context) }
        context.fill(0, 0, width, height, Theme.BACKDROP)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        // Opening: the window slides up a few pixels and fades in
        val sc = uiScale
        context.pose().pushMatrix()
        context.pose().scale(sc)
        openAnim.begin(context)
        try {
            drawWindow(context, (mouseX / sc).toInt(), (mouseY / sc).toInt())
        } finally {
            openAnim.end(context, panelX, panelY, panelX + panelW, panelY + panelH)
            context.pose().popMatrix()
        }
    }

    private fun drawWindow(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        val nowMs = System.currentTimeMillis()
        frameDt = if (lastFrame == 0L) 0f else ((nowMs - lastFrame) / 1000f).coerceIn(0f, 0.05f)
        lastFrame = nowMs
        layout()
        hitboxes.clear()
        bindRows.clear()
        commandBoxes.values.forEach { it.visible = false }
        notifyBoxes.values.forEach { it.first.visible = false; it.second.visible = false }
        notifyRows.clear()
        numberBoxes.values.forEach { it.visible = false }
        textBoxes.values.forEach { it.visible = false }
        val font = mc.font

        // Panel, title, sidebar
        Theme.panel(context, panelX, panelY, panelX + panelW, panelY + panelH)
        Theme.roundCorners(context, panelX, panelY + headerH, panelX + sidebarW, panelY + panelH, colSidebar, Theme.RADIUS, false, false, true, false)
        // Thin line between the sidebar and the options
        context.fill(panelX + sidebarW, panelY + headerH, panelX + sidebarW + 1, panelY + panelH, 0x40000000)
        Theme.header(context, panelX, panelY, panelX + panelW, panelY + headerH)
        context.themed(font, "§b❄ §f§lICE §3v$modVersion", panelX + 8, panelY + 7, -1, true)
        // Tabs closer together when the window is low (they must stay above "Edit HUD")
        val tabStep = ((panelH - headerH - 6 - 30) / tabs.size.coerceAtLeast(1)).coerceIn(19, 22)
        val tabsAreaTop = panelY + headerH + 6
        // Too many tabs for the window: the sidebar scrolls (mouse wheel over it), clipped above "Edit HUD"
        val tabsAreaBottom = panelY + panelH - 24 - 4
        maxTabScroll = (tabs.size * tabStep - (tabsAreaBottom - tabsAreaTop)).coerceAtLeast(0)
        tabScroll = tabScroll.coerceIn(0, maxTabScroll)
        val tabsTop = tabsAreaTop - tabScroll
        context.enableScissor(panelX, tabsAreaTop, panelX + sidebarW, tabsAreaBottom)
        // The selection box slides to the selected tab
        val targetMarker = (tabsTop + selectedTab * tabStep).toFloat()
        markerY = if (markerY.isNaN()) targetMarker else markerY + (targetMarker - markerY) * (1f - Math.pow(0.0001, frameDt.toDouble()).toFloat())
        if (kotlin.math.abs(markerY - targetMarker) < 0.5f) markerY = targetMarker
        // Drawn at a fractional position (smooth, no pixel steps)
        context.pose().pushMatrix()
        context.pose().translate(0f, markerY - tabsTop)
        Theme.roundFill(context, panelX + 4, tabsTop, panelX + sidebarW - 4, tabsTop + 18, colControlHover, 4)
        Theme.roundFill(context, panelX + 4, tabsTop + 4, panelX + 6, tabsTop + 14, colAccent, 1)
        context.pose().popMatrix()
        tabs.forEachIndexed { index, tab ->
            val y = tabsTop + index * tabStep
            val selected = index == selectedTab
            // Only the visible part of a tab can be clicked
            val top = maxOf(y, tabsAreaTop)
            val bottom = minOf(y + 18, tabsAreaBottom)
            if (bottom <= top) return@forEachIndexed
            val hover = inside(mouseX, mouseY, panelX + 4, top, panelX + sidebarW - 4, bottom)
            val hoverT = Anim.value("config/tabHover/${tab.name}", if (hover && !selected) 1f else 0f, 120f)
            if (hoverT > 0.01f && !selected) Theme.roundFill(context, panelX + 4, y, panelX + sidebarW - 4, y + 18, Anim.blend(colControl and 0x00FFFFFF, colControl, hoverT), 4)
            context.themed(font, tab.name, panelX + 12, y + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            hitboxes += Hitbox(panelX + 4, top, panelX + sidebarW - 4, bottom, false) {
                if (selectedTab != index) tabSwitchedAt = System.currentTimeMillis()
                selectedTab = index
                scroll = 0
                sectionScroll = 0
                sectionMarkerY = Float.NaN
                Config.ui.lastTab = tab.name
                Config.save()
            }
        }
        context.disableScissor()
        // Scroll bar when the tabs scroll
        if (maxTabScroll > 0) {
            val areaH = tabsAreaBottom - tabsAreaTop
            val barH = (areaH * areaH / (areaH + maxTabScroll)).coerceAtLeast(12)
            val barY = tabsAreaTop + (areaH - barH) * tabScroll / maxTabScroll
            context.fill(panelX + sidebarW - 3, barY, panelX + sidebarW - 1, barY + barH, 0x60FFFFFF)
        }

        val doneY = panelY + panelH - 24
        val doneHover = inside(mouseX, mouseY, panelX + 6, doneY, panelX + sidebarW - 6, doneY + 18)
        Theme.roundFill(context, panelX + 6, doneY, panelX + sidebarW - 6, doneY + 18, Anim.blend(colControl, colControlHover, Anim.value("config/editHud", if (doneHover) 1f else 0f, 120f)), 4)
        drawCentered(context, "Edit HUD", panelX + sidebarW / 2, doneY + 5)
        hitboxes += Hitbox(panelX + 6, doneY, panelX + sidebarW - 6, doneY + 18, false) { mc.gui.setScreen(PositionEditorScreen(this)) }

        // Columns layout: the sections of the tab in the middle, the options of the chosen one on the right
        val tabOptions = tabs[selectedTab].options()
        val selSection = if (columns) drawSections(context, tabOptions, mouseX, mouseY) else null
        if (selSection == "") settingsClosed = false

        // Options of the current tab, grouped into collapsible sections
        context.enableScissor(contentX, contentY, maxOf(contentX, contentRight), contentY + contentH)
        // Tab switch: the options slide in from the right (the clip area stays where it is)
        val tabT = if (columns && sectionSwitchedAt > tabSwitchedAt) easeOut((System.currentTimeMillis() - sectionSwitchedAt) / 160f).coerceAtMost(1f) else tabProgress
        context.pose().pushMatrix()
        context.pose().translate((1f - tabT) * 14f, 0f)
        var y = contentY - scroll
        var sectionOpen = true
        var featureOff = false
        var inSubGroup = false
        var subOpen = false
        var subLeft = -1
        // Expand / collapse: a section's options are drawn clipped to a growing / shrinking height
        var secKey: String? = null
        var secStart = 0
        var secFrac = 1f
        var clipping = false
        fun endSection() {
            val key = secKey ?: return
            val full = y - secStart
            if (sectionOpen) sectionHeights[key] = full
            if (clipping) {
                context.disableScissor()
                clipping = false
                y = secStart + (secFrac * full).toInt()
            }
            secKey = null
        }
        for (option in tabOptions) {
            if (option is Option.Header && selSection != null) {
                // Columns: only the chosen section, always open, no header row
                currentSection = option.text
                currentSub = ""
                featureOff = false
                inSubGroup = false
                sectionOpen = option.text == selSection
                continue
            }
            if (option is Option.Header) {
                endSection()
                val open = isExpanded(option.text)
                val key = tabs[selectedTab].name + "/" + option.text
                val frac = Anim.value("section/$key", if (open) 1f else 0f, 180f)
                featureOff = false
                inSubGroup = false
                currentSection = option.text
                currentSub = ""
                y += renderHeader(context, option, open, contentX, y, contentW, mouseX, mouseY)
                sectionOpen = frac > 0.001f
                secKey = key
                secStart = y
                secFrac = easeOut(frac)
                if (sectionOpen && frac < 1f) {
                    clipping = true
                    val visible = (secFrac * (sectionHeights[key] ?: contentH)).toInt()
                    context.enableScissor(contentX, maxOf(contentY, secStart), contentX + contentW, maxOf(maxOf(contentY, secStart), minOf(contentY + contentH, secStart + visible)))
                }
                continue
            }
            // Когда функция выключена, остальные её опции не показываются
            if (!sectionOpen || featureOff) continue
            if (option is Option.SubHeader) {
                currentSub = option.key
                inSubGroup = true
                subLeft = option.size
                subOpen = isExpanded(option.key)
                y += renderSubHeader(context, option, subOpen, contentX + 8, y, contentW - 8, mouseX, mouseY)
                continue
            }
            // A sized group ends after its last option
            val grouped = inSubGroup
            if (inSubGroup && subLeft > 0 && --subLeft == 0) inSubGroup = false
            if (grouped && !subOpen) continue
            val indent = if (grouped) 16 else 0
            y += renderOption(context, option, contentX + indent, y, contentW - indent, mouseX, mouseY)
            if (option is Option.Toggle && option.label == "Enabled" && !option.get()) featureOff = true
        }
        endSection()
        context.pose().popMatrix()
        // ...and fade in (covered by the panel color going away)
        if (tabT < 1f) {
            val alpha = ((1f - tabT) * ((Theme.PANEL ushr 24) and 0xFF)).toInt()
            context.fill(contentX, contentY, maxOf(contentX, contentRight), contentY + contentH, (Theme.PANEL and 0x00FFFFFF) or (alpha shl 24))
        }
        contentHeight = y + scroll - contentY
        context.disableScissor()

        // Drop text fields of deleted entries
        val alive = Config.commandKeybinds.entries.toSet()
        commandBoxes.keys.filter { it !in alive }.forEach { removeCommandBox(it) }
        val aliveRules = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<dev.ice.config.ChatNotifyEntry, Boolean>())
            .also { it.addAll(Config.misc.chatNotify.entries) }
        notifyBoxes.keys.filter { it !in aliveRules }.forEach { removeNotifyBoxes(it) }

        val maxScroll = (contentHeight - contentH).coerceAtLeast(0)
        if (scroll > maxScroll) scroll = maxScroll
        if (maxScroll > 0 && settingsFrac > 0.99f) {
            val barH = (contentH * contentH / contentHeight).coerceAtLeast(16)
            val barY = contentY + (contentH - barH) * scroll / maxScroll
            context.fill(contentX + contentW + 3, barY, contentX + contentW + 5, barY + barH, Theme.ACCENT_DIM)
        }
    }

    private val lightStyle get() = Theme.style == Theme.Style.LIGHT
    /** Faint section cards: a few % of white (black in the light style). */
    private val cardFill get() = if (lightStyle) 0x08000000 else 0x07FFFFFF
    private val cardBorder get() = if (lightStyle) 0x18000000 else 0x14FFFFFF

    /** Columns layout: draws the middle column (sections of the tab) and returns the chosen section ("" = tab without sections). */
    private fun drawSections(context: GuiGraphicsExtractor, options: List<Option>, mouseX: Int, mouseY: Int): String {
        val font = mc.font
        val tabName = tabs[selectedTab].name
        // Sections and the first option of each (its "Enabled" switch is shown in the list)
        val sections = LinkedHashMap<String, Option?>()
        var last: String? = null
        for (o in options) {
            if (o is Option.Header) {
                if (o.text !in sections) sections[o.text] = null
                last = o.text
            } else if (last != null && sections[last] == null && o !is Option.SubHeader && o !is Option.Info) {
                sections[last] = o
            }
        }
        val x1 = panelX + sidebarW + 1
        val x2 = panelX + sidebarW + middleW - 1
        // Last column of the window when the settings are closed: its bottom-right corner is round
        Theme.roundCorners(context, x1, panelY + headerH, x2, panelY + panelH, Theme.SECTION, Theme.RADIUS, false, false, false, panelX + panelW <= x2 + 2)
        context.fill(x2, panelY + headerH, x2 + 1, panelY + panelH, 0x40000000)
        if (sections.isEmpty()) {
            context.themed(font, "§8No sections", x1 + 8, panelY + headerH + 10, -1, false)
            return ""
        }
        val sel = Config.ui.lastSections[tabName]?.takeIf { it in sections } ?: sections.keys.first()
        // Title of the chosen section over the options
        if (settingsFrac > 0.6f) {
            val title = "§f§l$sel"
            context.themed(font, title, contentX + (contentW - font.width(title)) / 2, panelY + 7, -1, true)
        }

        val top = panelY + headerH + 4
        val bottom = panelY + panelH - 4
        val rowH = 20
        maxSectionScroll = (sections.size * rowH - (bottom - top)).coerceAtLeast(0)
        sectionScroll = sectionScroll.coerceIn(0, maxSectionScroll)
        context.enableScissor(x1, top, x2, bottom)
        // The selection box slides to the chosen section (like the tabs)
        val selIndex = sections.keys.indexOf(sel)
        val markerTarget = (top - sectionScroll + selIndex * rowH).toFloat()
        sectionMarkerY = if (sectionMarkerY.isNaN()) markerTarget else sectionMarkerY + (markerTarget - sectionMarkerY) * (1f - Math.pow(0.0001, frameDt.toDouble()).toFloat())
        if (kotlin.math.abs(sectionMarkerY - markerTarget) < 0.5f) sectionMarkerY = markerTarget
        run {
            val markerColor = if (settingsClosed) colControl else colControlHover
            context.pose().pushMatrix()
            context.pose().translate(0f, sectionMarkerY)
            Theme.roundFill(context, x1 + 4, 0, x2 - 4, rowH - 2, markerColor, 4)
            Theme.roundOutline(context, x1 + 4, 0, x2 - 4, rowH - 2, (colAccent and 0x00FFFFFF) or 0x50000000, 4)
            if (!settingsClosed) Theme.roundFill(context, x1 + 4, 4, x1 + 6, rowH - 6, colAccent, 1)
            context.pose().popMatrix()
        }
        var y = top - sectionScroll
        for ((name, first) in sections) {
            val selected = name == sel
            val visTop = maxOf(y, top)
            val visBottom = minOf(y + rowH - 2, bottom)
            val hover = visBottom > visTop && inside(mouseX, mouseY, x1 + 4, visTop, x2 - 4, visBottom)
            val hoverT = Anim.value("config/sectionHover/$tabName/$name", if (hover && !selected) 1f else 0f, 120f)
            // Every row is a faint card with a barely visible frame, so the list doesn't blend together
            if (!selected) {
                Theme.roundFill(context, x1 + 4, y, x2 - 4, y + rowH - 2, cardFill, 4)
                Theme.roundOutline(context, x1 + 4, y, x2 - 4, y + rowH - 2, cardBorder, 4)
            }
            if (hoverT > 0.01f && !selected) Theme.roundFill(context, x1 + 5, y + 1, x2 - 5, y + rowH - 3, Anim.blend(colControl and 0x00FFFFFF, colControl, hoverT), 3)
            // The section's own on/off switch ("Enabled" as its first option)
            val switch: Pair<() -> Boolean, (Boolean) -> Unit>? = when {
                first is Option.Toggle && first.label == "Enabled" -> first.get to first.set
                first is Option.GearToggle && first.label == "Enabled" -> first.get to first.set
                else -> null
            }
            val textMax = x2 - 4 - (x1 + 12) - (if (switch != null) 30 else 4)
            var label = name
            if (font.width(label) > textMax) {
                while (label.isNotEmpty() && font.width("$label…") > textMax) label = label.dropLast(1)
                label = "$label…"
            }
            val textT = Anim.value("config/sectionText/$tabName/$name", if (selected && !settingsClosed) 1f else 0f, 140f)
            context.themed(font, label, x1 + 12 + (textT * 2).toInt(), y + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            if (switch != null) {
                val sx = x2 - 4 - 28
                drawSwitch(context, sx, y + 4, switch.first(), "$tabName/$name/list")
                if (visBottom > visTop) hitboxes += Hitbox(sx - 2, visTop, x2 - 4, visBottom, false) {
                    switch.second(!switch.first())
                    Config.save()
                }
            }
            if (visBottom > visTop) hitboxes += Hitbox(x1 + 4, visTop, x2 - 4, visBottom, false) {
                if (selected && !settingsClosed) {
                    // Click on the open section again: close the settings column
                    settingsClosed = true
                } else {
                    if (sel != name || settingsClosed) sectionSwitchedAt = System.currentTimeMillis()
                    settingsClosed = false
                    Config.ui.lastSections[tabName] = name
                    scroll = 0
                    Config.save()
                }
            }
            y += rowH
        }
        context.disableScissor()
        if (maxSectionScroll > 0) {
            val areaH = bottom - top
            val barH = (areaH * areaH / (areaH + maxSectionScroll)).coerceAtLeast(12)
            val barY = top + (areaH - barH) * sectionScroll / maxSectionScroll
            context.fill(x2 - 3, barY, x2 - 1, barY + barH, 0x60FFFFFF)
        }
        return sel
    }

    private fun renderHeader(context: GuiGraphicsExtractor, header: Option.Header, open: Boolean, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int): Int {
        val h = 20
        val hover = inside(mouseX, mouseY, x, y, x + w, y + h - 2) && inContent(mouseX, mouseY)
        Theme.smallShadow(context, x, y, x + w, y + h - 2)
        context.fill(x, y, x + w, y + h - 2, if (hover) Theme.SECTION_HOVER else Theme.SECTION)
        context.fill(x, y, x + 2, y + h - 2, colAccent)
        context.fill(x, y + h - 3, x + w, y + h - 2, if (open) Theme.ACCENT_DIM else Theme.SECTION)
        val arrow = if (open) "▼" else "▶"
        context.themed(mc.font, "§b$arrow §f§l${header.text}", x + 8, y + 5, -1, true)
        hitboxes += Hitbox(x, y, x + w, y + h - 2, true) { toggleSection(header.text) }
        return h + 2
    }

    private fun renderSubHeader(context: GuiGraphicsExtractor, header: Option.SubHeader, open: Boolean, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int): Int {
        val h = 18
        val hover = inside(mouseX, mouseY, x, y, x + w, y + h - 2) && inContent(mouseX, mouseY)
        context.fill(x, y, x + w, y + h - 2, if (hover) Theme.SECTION_HOVER else Theme.ROW)
        context.fill(x, y, x + 2, y + h - 2, Theme.ACCENT_DIM)
        val arrow = if (open) "▼" else "▶"
        context.themed(mc.font, "§3$arrow §b${header.text}", x + 8, y + 4, -1, false)
        hitboxes += Hitbox(x, y, x + w, y + h - 2, true) { toggleSection(header.key) }
        return h + 2
    }

    /** Draws an option and returns its height. */
    private fun renderOption(context: GuiGraphicsExtractor, option: Option, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val rowH = 20
        val rowHover = inside(mouseX, mouseY, x, y, x + w, y + rowH) && inContent(mouseX, mouseY)

        return when (option) {
            is Option.Header -> 0
            is Option.SubHeader -> 0

            is Option.Toggle -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                drawSwitch(context, x + w - 32, y + 4, option.get(), "${tabs[selectedTab].name}/$currentSection/$currentSub/${option.label}")
                option.sound?.let { noteButton(context, it, x + w - 32 - 6 - 16, y, mouseX, mouseY) }
                hitboxes += Hitbox(x, y, x + w, y + rowH - 2, true) {
                    option.set(!option.get())
                    Config.save()
                }
                rowH
            }

            is Option.Choice<*> -> {
                renderChoice(context, option, x, y, w, rowH, rowHover, mouseX, mouseY)
                rowH
            }

            is Option.Stepper -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                val valueText = "${option.get()}${option.suffix}"
                val plusX2 = x + w - 6
                val plusX1 = plusX2 - 14
                val minusX2 = plusX1 - 46
                val minusX1 = minusX2 - 14
                drawSmallButton(context, "-", minusX1, y + 2, minusX2, y + 16, mouseX, mouseY)
                drawSmallButton(context, "+", plusX1, y + 2, plusX2, y + 16, mouseX, mouseY)
                drawCentered(context, valueText, (minusX2 + plusX1) / 2, y + 5)
                hitboxes += Hitbox(minusX1, y + 2, minusX2, y + 16, true) {
                    option.set((option.get() - option.step).coerceAtLeast(option.min))
                    Config.save()
                }
                hitboxes += Hitbox(plusX1, y + 2, plusX2, y + 16, true) {
                    option.set((option.get() + option.step).coerceAtMost(option.max))
                    Config.save()
                }
                rowH
            }

            is Option.Slider -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                val value = option.get().coerceIn(option.min, option.max)
                val valueText = option.format?.invoke(value) ?: "$value${option.suffix}"
                context.themed(font, valueText, x + w - 6 - font.width(valueText), y + 5, colText, false)
                // Track with the filled part and a knob
                val tx2 = x + w - 40
                val tx1 = tx2 - 110
                val range = (option.max - option.min).coerceAtLeast(1)
                val frac = (value - option.min).toFloat() / range
                val knobX = tx1 + ((tx2 - tx1) * frac).toInt()
                context.fill(tx1, y + 7, tx2, y + 10, colOff)
                context.fill(tx1, y + 7, knobX, y + 10, Theme.SWITCH_ON)
                Theme.knobShadow(context, knobX - 2, y + 3, knobX + 3, y + 14)
                context.fill(knobX - 2, y + 3, knobX + 3, y + 14, Theme.KNOB)
                hitboxes += Hitbox(tx1 - 4, y + 1, tx2 + 4, y + 17, true) {
                    dragging = DragSlider(option, tx1, tx2)
                    dragTo(lastClickX)
                }
                rowH
            }

            is Option.Keybind -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                val text = if (listeningId === option) "§e> ... <" else KeyUtils.keyName(option.get())
                val bx2 = x + w - 6
                val bx1 = bx2 - 80
                drawSmallButton(context, text, bx1, y + 2, bx2, y + 16, mouseX, mouseY)
                hitboxes += Hitbox(bx1, y + 2, bx2, y + 16, true) { startListening(option) { code -> option.set(code) } }
                rowH
            }

            is Option.ColorPick -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                val c = option.color()
                // Click the color itself to open the picker
                val swX2 = x + w - 6
                val swX1 = swX2 - 44
                val swHover = inside(mouseX, mouseY, swX1, y + 2, swX2, y + 16)
                context.fill(swX1 - 1, y + 1, swX2 + 1, y + 17, if (swHover) Theme.ACCENT else Theme.FIELD_BORDER)
                var cxx = swX1
                var col = 0
                while (cxx < swX2) {
                    context.fill(cxx, y + 2, minOf(cxx + 4, swX2), y + 9, if (col % 2 == 0) 0xFF555555.toInt() else 0xFF888888.toInt())
                    context.fill(cxx, y + 9, minOf(cxx + 4, swX2), y + 16, if (col % 2 == 0) 0xFF888888.toInt() else 0xFF555555.toInt())
                    cxx += 4; col++
                }
                context.fill(swX1, y + 2, swX2, y + 16, c.current())
                val hexText = if (c.chroma) "§7chroma" else "§7#%06X%02X".format(c.argb and 0xFFFFFF, (c.argb ushr 24) and 0xFF)
                context.themed(font, hexText, swX1 - font.width(hexText) - 6, y + 5, -1, false)
                hitboxes += Hitbox(swX1, y + 2, swX2, y + 16, true) {
                    mc.gui.setScreen(ColorPickerScreen(this, option.label, option.color()))
                }
                rowH
            }

            is Option.GearToggle -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                val swX1 = x + w - 32
                drawSwitch(context, swX1, y + 4, option.get(), "${tabs[selectedTab].name}/$currentSection/$currentSub/g/${option.label}")
                val gX2 = swX1 - 6
                val gX1 = gX2 - 16
                val gHover = inside(mouseX, mouseY, gX1, y + 1, gX2, y + 17) && inContent(mouseX, mouseY)
                context.fill(gX1, y + 1, gX2, y + 17, if (gHover) colControlHover else colControl)
                if (gHover) context.fill(gX1, y + 16, gX2, y + 17, colAccent)
                drawCentered(context, if (gHover) "§b⚙" else "§7⚙", (gX1 + gX2) / 2 + 1, y + 5)
                hitboxes += Hitbox(gX1, y + 1, gX2, y + 17, true) { mc.gui.setScreen(option.open()) }
                option.sound?.let { noteButton(context, it, gX1 - 4 - 16, y, mouseX, mouseY) }
                hitboxes += Hitbox(swX1 - 2, y + 1, swX1 + 28, y + 17, true) {
                    option.set(!option.get())
                    Config.save()
                }
                rowH
            }

            is Option.HitboxRow -> {
                val setting = option.setting()
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                val swX1 = x + w - 32
                drawSwitch(context, swX1, y + 4, setting.enabled, "${tabs[selectedTab].name}/$currentSection/$currentSub/h/${option.label}")
                // Gear button (settings)
                val gX2 = swX1 - 6
                val gX1 = gX2 - 16
                val gHover = inside(mouseX, mouseY, gX1, y + 1, gX2, y + 17) && inContent(mouseX, mouseY)
                context.fill(gX1, y + 1, gX2, y + 17, if (gHover) colControlHover else colControl)
                if (gHover) context.fill(gX1, y + 16, gX2, y + 17, colAccent)
                drawCentered(context, if (gHover) "§b⚙" else "§7⚙", (gX1 + gX2) / 2 + 1, y + 5)
                // Small color dot (+ size) as a hint of the current settings
                if (setting.enabled && option.fixedColors.isEmpty()) {
                    val dX2 = gX1 - 6
                    val dX1 = dX2 - 10
                    context.fill(dX1 - 1, y + 4, dX2 + 1, y + 14, Theme.FIELD_BORDER)
                    context.fill(dX1, y + 5, dX2, y + 13, setting.color.current())
                    if (option.sizable && setting.scale != 1.0) {
                        val sizeText = "§8x%.2f".format(setting.scale)
                        context.themed(font, sizeText, dX1 - 6 - font.width(sizeText), y + 5, -1, false)
                    }
                }
                val open = { mc.gui.setScreen(
                        ColorPickerScreen(
                            this, option.label, setting.color, setting, option.sizable, option.onEnable,
                            colorEditable = option.fixedColors.isEmpty(), fixedColors = option.fixedColors,
                        ),
                    )
                }
                // Only the gear opens the settings, only the switch turns the hitbox on/off; the color is just shown
                hitboxes += Hitbox(gX1, y + 1, gX2, y + 17, true) { open() }
                hitboxes += Hitbox(swX1 - 2, y + 1, swX1 + 28, y + 17, true) {
                    setting.enabled = !setting.enabled
                    if (setting.enabled) option.onEnable()
                    Config.save()
                }
                rowH
            }

            is Option.TextField -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                val icon = option.icon
                if (icon != null) {
                    context.item(icon, x + 4, y)
                    context.themed(font, option.label, x + 24, y + 5, colText, false)
                } else {
                    context.themed(font, option.label, x + 10, y + 5, colText, false)
                }
                // Reset (↺) on the right, the text field left of it
                val rX2 = x + w - 6
                val rX1 = rX2 - 16
                drawSmallButton(context, "↺", rX1, y + 1, rX2, y + 17, mouseX, mouseY)
                val box = textBox(option)
                hitboxes += Hitbox(rX1, y + 1, rX2, y + 17, true) {
                    option.set(option.default)
                    box.setValue(option.default)
                    Config.save()
                }
                val boxW = (w / 2).coerceAtMost(170)
                box.setX(rX1 - 4 - boxW)
                box.setY(y + 1)
                box.setWidth(boxW)
                box.visible = y >= contentY && y + 16 <= contentY + contentH
                if (box.visible) box.extractRenderState(context, mouseX, mouseY, 0f)
                rowH
            }

            is Option.NumberField -> {
                context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
                Theme.frame(context, x, y, x + w, y + rowH - 2)
                context.themed(font, option.label, x + 10, y + 5, colText, false)
                context.themed(font, "§8max ${option.max}", x + w - 6 - 44 - font.width("max ${option.max}") - 6, y + 5, -1, false)
                val box = numberBox(option)
                box.setX(x + w - 6 - 44)
                box.setY(y + 1)
                box.setWidth(44)
                box.visible = y >= contentY && y + 16 <= contentY + contentH
                if (!box.isFocused) {
                    // Typed less than the minimum (or nothing) and left the box: the minimum / current value
                    val typed = box.value.filter { it.isDigit() }.toIntOrNull()
                    if (typed == null || typed < option.min) {
                        if (typed != null) { option.set(option.min); Config.save() }
                        updatingNumber = true
                        box.setValue(option.get().coerceIn(option.min, option.max).toString())
                        updatingNumber = false
                    }
                }
                if (box.visible) box.extractRenderState(context, mouseX, mouseY, 0f)
                rowH
            }

            is Option.CommandBind -> {
                renderCommandBind(context, option.entry, x, y, w, mouseX, mouseY)
                22
            }

            is Option.NotifyRule -> {
                renderNotifyRule(context, option.entry, x, y, w, mouseX, mouseY)
                22
            }

            is Option.RuleRow -> {
                renderRuleRow(context, option.rule, x, y, w, mouseX, mouseY)
                22
            }

            is Option.Info -> {
                // Long hints wrap to the next line instead of going past the window
                val lines = wrap(option.text(), w - 20)
                lines.forEachIndexed { i, line -> context.themed(font, line, x + 10, y + 2 + i * 10, -1, false) }
                2 + lines.size * 10
            }

            is Option.Button -> {
                val hover = inside(mouseX, mouseY, x, y, x + w, y + rowH - 2) && inContent(mouseX, mouseY)
                context.fill(x, y, x + w, y + rowH - 2, if (hover) colControlHover else colControl)
                drawCentered(context, option.label, x + w / 2, y + 5)
                hitboxes += Hitbox(x, y, x + w, y + rowH - 2, true) { option.action() }
                rowH
            }
        }
    }

    /** Highlight rule row: [color] name, type ... [on/off] [x]; the rest of the row opens the editor. */
    private fun renderRuleRow(context: GuiGraphicsExtractor, rule: dev.ice.config.HighlightRule, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int) {
        val rowHover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inContent(mouseX, mouseY)
        context.fill(x, y, x + w, y + 20, if (rowHover) colRowHover else colRow)
        Theme.frame(context, x, y, x + w, y + 20)
        val top = y + 3
        val bottom = y + 17

        context.fill(x + 6, y + 6, x + 14, y + 14, rule.colorSetting.current())

        val delX2 = x + w - 4
        val delX1 = delX2 - 14
        drawSmallButton(context, "§c✕", delX1, top, delX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(delX1, top, delX2, bottom, true) {
            Config.data.customHighlight.rules.remove(rule)
            Config.save()
        }
        val togX2 = delX1 - 6
        val togX1 = togX2 - 26
        drawSwitch(context, togX1, top + 2, rule.enabled, "rule/on/" + System.identityHashCode(rule))
        hitboxes += Hitbox(togX1, top, togX2, bottom, true) {
            rule.enabled = !rule.enabled
            Config.save()
        }
        val textW = togX1 - 8 - (x + 20)
        val type = "§7" + rule.type.displayName
        val typeW = font.width(type).coerceAtMost(textW / 2)
        context.themed(font, trimToWidth(type, typeW), togX1 - 6 - typeW, y + 6, -1, false)
        val area = if (rule.islands.isEmpty()) "" else " §8(" + Islands.label(rule.islands) + ")"
        context.themed(font, trimToWidth("§f" + rule.displayName() + area, textW - typeW - 8), x + 20, y + 6, -1, false)
        // The rest of the row edits (added last: clicks go to the first hitbox found, the buttons above win)
        hitboxes += Hitbox(x, y, x + w, y + 20, true) { mc.gui.setScreen(HighlightRuleScreen(this, rule)) }
    }

    /** Command keybind row: [key] [command] [islands] [on/off] [x]. */
    private var draggedRule: dev.ice.config.ChatNotifyEntry? = null
    private val notifyRows = java.util.IdentityHashMap<dev.ice.config.ChatNotifyEntry, Int>()

    private fun notifyBoxesFor(e: dev.ice.config.ChatNotifyEntry): Pair<EditBox, EditBox> = notifyBoxes.getOrPut(e) {
        fun box(hint: String, value: String, set: (String) -> Unit) = EditBox(mc.font, 0, 0, 100, 14, Component.literal(hint)).also { b ->
            b.setMaxLength(100)
            b.setHint(Component.literal("§8$hint"))
            b.setValue(value)
            b.setResponder { set(it); Config.save() }
            addWidget(b)
        }
        box("Text in chat", e.message) { e.message = it } to box("Title (empty = message)", e.notification) { e.notification = it }
    }

    private fun removeNotifyBoxes(e: dev.ice.config.ChatNotifyEntry) {
        notifyBoxes.remove(e)?.let { (a, b) ->
            if (focused === a || focused === b) setFocused(null)
            removeWidget(a)
            removeWidget(b)
        }
    }

    private fun dragRuleTo(mouseY: Double) {
        val entry = draggedRule ?: return
        val list = Config.misc.chatNotify.entries
        val target = notifyRows.entries.firstOrNull { (e, ry) -> e !== entry && mouseY >= ry && mouseY < ry + 22 }?.key ?: return
        val to = list.indexOf(target)
        if (to < 0 || !list.remove(entry)) return
        list.add(to, entry)
    }

    /**
     * Custom Chat Notify rule, one row like a command keybind:
     *  [≡] [text in chat] → [title on screen] [islands] [Title] [Sound] [♪] [color] [switch] [x]
     */
    private fun renderNotifyRule(context: GuiGraphicsExtractor, e: dev.ice.config.ChatNotifyEntry, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int) {
        notifyRows[e] = y
        val font = mc.font
        val dragged = draggedRule === e
        val rowHover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inContent(mouseX, mouseY)
        context.fill(x, y, x + w, y + 20, if (dragged) Theme.SECTION_HOVER else if (rowHover) colRowHover else colRow)
        Theme.frame(context, x, y, x + w, y + 20)
        if (dragged) context.fill(x, y, x + 2, y + 20, colAccent)
        val top = y + 3
        val bottom = y + 17
        val visible = top >= contentY && bottom <= contentY + contentH

        // drag handle
        val hX1 = x + 4
        val hX2 = hX1 + 12
        val hHover = inside(mouseX, mouseY, hX1, top, hX2, bottom) && inContent(mouseX, mouseY)
        context.themed(font, if (dragged || hHover) "§b≡" else "§7≡", hX1 + 3, top + 3, -1, false)
        hitboxes += Hitbox(hX1, top, hX2, bottom, true) { draggedRule = e }

        // right side, right to left: delete, switch, color, ♪, Sound, Title, islands
        val delX2 = x + w - 4
        val delX1 = delX2 - 14
        drawSmallButton(context, "§c✕", delX1, top, delX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(delX1, top, delX2, bottom, true) {
            Config.misc.chatNotify.entries.remove(e)
            removeNotifyBoxes(e)
            Config.save()
        }
        val swX1 = delX1 - 32
        drawSwitch(context, swX1, top + 1, e.enabled, "notify/" + System.identityHashCode(e))
        hitboxes += Hitbox(swX1 - 2, top, swX1 + 28, bottom, true) { e.enabled = !e.enabled; Config.save() }
        val colX2 = swX1 - 6
        val colX1 = colX2 - 14
        context.fill(colX1 - 1, top - 1, colX2 + 1, bottom + 1, Theme.FIELD_BORDER)
        context.fill(colX1, top, colX2, bottom, e.color.current() or 0xFF000000.toInt())
        hitboxes += Hitbox(colX1, top, colX2, bottom, true) { mc.gui.setScreen(ColorPickerScreen(this, "Chat Notify color", e.color)) }
        val noteX2 = colX1 - 4
        val noteX1 = noteX2 - 14
        val custom = dev.ice.utils.Sounds.entry(e.soundId) != null
        drawSmallButton(context, if (custom) "§b♪" else "§7♪", noteX1, top, noteX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(noteX1, top, noteX2, bottom, true) {
            mc.gui.setScreen(SoundPickScreen(this, "Custom Chat Notify", { e.soundId }, { e.soundId = it }))
        }
        val sndX2 = noteX1 - 2
        val sndX1 = sndX2 - 40
        drawSmallButton(context, (if (e.sound) "§a" else "§c") + "Sound", sndX1, top, sndX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(sndX1, top, sndX2, bottom, true) { e.sound = !e.sound; Config.save() }
        val titX2 = sndX1 - 2
        val titX1 = titX2 - 36
        drawSmallButton(context, (if (e.notify) "§a" else "§c") + "Title", titX1, top, titX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(titX1, top, titX2, bottom, true) { e.notify = !e.notify; Config.save() }
        val islX2 = titX1 - 4
        val islX1 = islX2 - 80
        drawSmallButton(context, trimToWidth(Islands.label(e.islands), 74), islX1, top, islX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(islX1, top, islX2, bottom, true) { mc.gui.setScreen(IslandSelectScreen(this, e.islands, "Chat Notify islands")) }

        // two text fields share the rest: text in chat → title on screen
        val (msgBox, titleBox) = notifyBoxesFor(e)
        val fx1 = hX2 + 2
        val fx2 = islX1 - 4
        val arrow = 12
        val half = (fx2 - fx1 - arrow) / 2
        msgBox.setX(fx1); msgBox.setY(top); msgBox.setWidth(half.coerceAtLeast(20))
        msgBox.visible = visible
        if (visible) msgBox.extractRenderState(context, mouseX, mouseY, 0f)
        context.themed(font, "§8→", fx1 + half + 2, top + 3, -1, false)
        titleBox.setX(fx1 + half + arrow); titleBox.setY(top); titleBox.setWidth((fx2 - fx1 - half - arrow).coerceAtLeast(20))
        titleBox.visible = visible
        if (visible) titleBox.extractRenderState(context, mouseX, mouseY, 0f)
    }

    /** Command keybind being dragged by its handle, and where each row was drawn this frame. */
    private var draggedBind: CommandKeybind? = null
    private val bindRows = java.util.IdentityHashMap<CommandKeybind, Int>()

    /** Dragging a command keybind: it takes the place of the row under the mouse. */
    private fun dragBindTo(mouseY: Double) {
        val entry = draggedBind ?: return
        val list = Config.commandKeybinds.entries
        val target = bindRows.entries.firstOrNull { (e, ry) -> e !== entry && mouseY >= ry && mouseY < ry + 22 }?.key ?: return
        val to = list.indexOf(target)
        if (to < 0 || !list.remove(entry)) return
        list.add(to, entry)
    }

    private fun renderCommandBind(context: GuiGraphicsExtractor, entry: CommandKeybind, x: Int, y: Int, w: Int, mouseX: Int, mouseY: Int) {
        bindRows[entry] = y
        val dragged = draggedBind === entry
        val rowHover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inContent(mouseX, mouseY)
        context.fill(x, y, x + w, y + 20, if (dragged) Theme.SECTION_HOVER else if (rowHover) colRowHover else colRow)
        Theme.frame(context, x, y, x + w, y + 20)
        if (dragged) context.fill(x, y, x + 2, y + 20, colAccent)

        val top = y + 3
        val bottom = y + 17

        // drag handle
        val handleX1 = x + 4
        val handleX2 = handleX1 + 12
        val handleHover = inside(mouseX, mouseY, handleX1, top, handleX2, bottom) && inContent(mouseX, mouseY)
        context.themed(mc.font, if (dragged || handleHover) "§b≡" else "§7≡", handleX1 + 3, top + 3, -1, false)
        hitboxes += Hitbox(handleX1, top, handleX2, bottom, true) { draggedBind = entry }

        // 1. key
        val keyX1 = handleX2 + 2
        val keyX2 = keyX1 + 64
        val keyText = if (listeningId === entry) "§e> ... <" else KeyUtils.keyName(entry.key)
        drawSmallButton(context, keyText, keyX1, top, keyX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(keyX1, top, keyX2, bottom, true) { startListening(entry) { code -> entry.key = code } }

        // right to left: delete, on/off, islands
        val delX2 = x + w - 4
        val delX1 = delX2 - 14
        drawSmallButton(context, "§c✕", delX1, top, delX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(delX1, top, delX2, bottom, true) {
            Config.commandKeybinds.entries.remove(entry)
            removeCommandBox(entry)
            Config.save()
        }

        val togX2 = delX1 - 4
        val togX1 = togX2 - 26
        drawSwitch(context, togX1, top + 2, entry.enabled, "cmd/" + System.identityHashCode(entry))
        hitboxes += Hitbox(togX1, top, togX2, bottom, true) {
            entry.enabled = !entry.enabled
            Config.save()
        }

        val islX2 = togX1 - 4
        val islX1 = islX2 - 92
        drawSmallButton(context, trimToWidth(Islands.label(entry.islands), 86), islX1, top, islX2, bottom, mouseX, mouseY)
        hitboxes += Hitbox(islX1, top, islX2, bottom, true) {
            mc.gui.setScreen(IslandSelectScreen(this, entry))
        }

        // 2. command (vanilla EditBox — receives SDL3 text input)
        val box = commandBox(entry)
        box.setX(keyX2 + 4)
        box.setY(top)
        box.setWidth(islX1 - 4 - (keyX2 + 4))
        // Clickable only while fully inside the visible area
        box.visible = top >= contentY && bottom <= contentY + contentH
        if (box.visible) box.extractRenderState(context, mouseX, mouseY, 0f)
    }

    /** ♪ button (like the gear): opens the sound picker of [alert]; light blue when a non-default sound is picked. */
    private fun noteButton(context: GuiGraphicsExtractor, alert: dev.ice.utils.Sounds.Alert, x1: Int, y: Int, mouseX: Int, mouseY: Int) {
        val x2 = x1 + 16
        val hover = inside(mouseX, mouseY, x1, y + 1, x2, y + 17) && inContent(mouseX, mouseY)
        val custom = dev.ice.utils.Sounds.entry(Config.data.sounds.selected[alert.key]) != null
        context.fill(x1, y + 1, x2, y + 17, if (hover) colControlHover else colControl)
        if (hover) context.fill(x1, y + 16, x2, y + 17, colAccent)
        drawCentered(context, if (hover || custom) "§b♪" else "§7♪", (x1 + x2) / 2 + 1, y + 5)
        hitboxes += Hitbox(x1, y + 1, x2, y + 17, true) {
            mc.gui.setScreen(
                SoundPickScreen(this, alert.label, { Config.data.sounds.selected[alert.key] ?: dev.ice.utils.Sounds.DEFAULT_ID }) {
                    dev.ice.utils.Sounds.select(alert.key, it)
                },
            )
        }
    }

    /** A switch; [key] keeps its animation (the knob slides, the color fades) across frames. */
    private fun drawSwitch(context: GuiGraphicsExtractor, x1: Int, y1: Int, on: Boolean, key: String = "$x1,$y1") =
        Anim.switch(context, x1, y1, on, "config/$key")

    /** Word wrap with §-colors carried over to the next line. */
    private fun wrap(text: String, maxWidth: Int): List<String> {
        val font = mc.font
        if (font.width(text) <= maxWidth) return listOf(text)
        val lines = ArrayList<String>()
        var line = ""
        for (word in text.split(" ")) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (font.width(candidate) <= maxWidth || line.isEmpty()) {
                line = candidate
            } else {
                lines += line
                val color = Regex("§[0-9a-fk-or]").findAll(line).lastOrNull()?.value.orEmpty()
                line = color + word
            }
        }
        if (line.isNotEmpty()) lines += line
        return lines
    }

    private fun trimToWidth(text: String, maxWidth: Int): String {
        val font = mc.font
        if (font.width(text) <= maxWidth) return text
        var t = text
        while (t.isNotEmpty() && font.width("$t…") > maxWidth) t = t.dropLast(1)
        return "$t…"
    }

    private fun <T> renderChoice(
        context: GuiGraphicsExtractor, option: Option.Choice<T>, x: Int, y: Int, w: Int, rowH: Int,
        rowHover: Boolean, mouseX: Int, mouseY: Int,
    ) {
        val font = mc.font
        context.fill(x, y, x + w, y + rowH - 2, if (rowHover) colRowHover else colRow)
        Theme.frame(context, x, y, x + w, y + rowH - 2)
        context.themed(font, option.label, x + 10, y + 5, colText, false)
        val text = "◀ ${option.name(option.get())} ▶"
        val bx2 = x + w - 6
        val bx1 = bx2 - (font.width(text) + 12).coerceAtLeast(110)
        drawSmallButton(context, text, bx1, y + 2, bx2, y + 16, mouseX, mouseY)
        hitboxes += Hitbox(bx1, y + 2, bx2, y + 16, true) { button ->
            val values = option.values
            val index = values.indexOf(option.get())
            val delta = if (button == InputConstants.MOUSE_BUTTON_RIGHT) -1 else 1
            option.set(values[(index + delta + values.size) % values.size])
            Config.save()
        }
    }

    private fun drawSmallButton(context: GuiGraphicsExtractor, text: String, x1: Int, y1: Int, x2: Int, y2: Int, mouseX: Int, mouseY: Int) {
        val hover = inside(mouseX, mouseY, x1, y1, x2, y2) && inContent(mouseX, mouseY)
        context.fill(x1, y1, x2, y2, if (hover) colControlHover else colControl)
        drawCentered(context, text, (x1 + x2) / 2, y1 + 3)
    }

    private fun drawCentered(context: GuiGraphicsExtractor, text: String, centerX: Int, y: Int) {
        context.themed(mc.font, text, centerX - mc.font.width(text) / 2, y, -1, false)
    }

    private fun inside(mx: Int, my: Int, x1: Int, y1: Int, x2: Int, y2: Int) = mx in x1 until x2 && my in y1 until y2

    private fun inContent(mx: Int, my: Int) = settingsFrac > 0.99f && inside(mx, my, contentX, contentY, contentRight, contentY + contentH)

    // ---------- Input ----------

    /** A slider being dragged and its track (screen x). */
    private class DragSlider(val option: Option.Slider, val x1: Int, val x2: Int)

    private var dragging: DragSlider? = null
    private var lastClickX = 0.0

    private fun dragTo(mouseX: Double) {
        val d = dragging ?: return
        val o = d.option
        val frac = ((mouseX - d.x1) / (d.x2 - d.x1).coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val value = (o.min + Math.round(frac * (o.max - o.min))).toInt()
        if (value != o.get()) o.set(value)
    }

    override fun mouseDragged(raw: MouseButtonEvent, rawDx: Double, rawDy: Double): Boolean {
        val event = scaled(raw)
        val dx = rawDx / uiScale
        val dy = rawDy / uiScale
        if (draggedBind != null) {
            dragBindTo(event.y())
            return true
        }
        if (draggedRule != null) {
            dragRuleTo(event.y())
            return true
        }
        if (dragging != null) {
            dragTo(event.x())
            return true
        }
        return super.mouseDragged(event, dx, dy)
    }

    override fun mouseReleased(raw: MouseButtonEvent): Boolean {
        val event = scaled(raw)
        if (draggedBind != null || draggedRule != null) {
            draggedBind = null
            draggedRule = null
            Config.save()
            return true
        }
        if (dragging != null) {
            dragging = null
            Config.save()
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseClicked(raw: MouseButtonEvent, doubled: Boolean): Boolean {
        val event = scaled(raw)
        lastClickX = event.x()
        if (listeningSetter != null) {
            finishListening(Keys.mouse(event.button()))
            return true
        }
        val mx = event.x().toInt()
        val my = event.y().toInt()
        for (box in hitboxes.toList()) {
            if (box.clip && !inContent(mx, my)) continue
            if (inside(mx, my, box.x1, box.y1, box.x2, box.y2)) {
                setFocused(null)
                box.onClick(event.button())
                return true
            }
        }
        // Text fields (vanilla widgets) handle their own clicks and focus
        val handled = super.mouseClicked(event, doubled)
        if (!handled) setFocused(null)
        return handled
    }

    override fun mouseScrolled(rawX: Double, rawY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        val mouseX = rawX / uiScale
        val mouseY = rawY / uiScale
        // Over the sidebar: the tabs scroll (if they don't fit)
        if (mouseX >= panelX && mouseX < panelX + sidebarW && maxTabScroll > 0) {
            tabScroll = (tabScroll - (verticalAmount * 20).toInt()).coerceIn(0, maxTabScroll)
            return true
        }
        // Over the sections column
        if (columns && mouseX >= panelX + sidebarW && mouseX < panelX + sidebarW + middleW) {
            if (maxSectionScroll > 0) sectionScroll = (sectionScroll - (verticalAmount * 20).toInt()).coerceIn(0, maxSectionScroll)
            return true
        }
        val maxScroll = (contentHeight - contentH).coerceAtLeast(0)
        scroll = (scroll - (verticalAmount * 20).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (listeningSetter != null) {
            // Esc clears the binding
            finishListening(if (event.key() == InputConstants.KEY_ESCAPE) Keys.NONE else event.key())
            return true
        }
        // While a text field is focused, Esc/Enter just leave the field instead of closing the menu
        if (focused is EditBox && (event.key() == InputConstants.KEY_ESCAPE || event.key() == InputConstants.KEY_RETURN)) {
            setFocused(null)
            Config.save()
            return true
        }
        return super.keyPressed(event)
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        listeningId = null
        listeningSetter = null
        Config.save()
        mc.gui.setScreen(parent)
    }
}
