package dev.ice

import com.mojang.brigadier.Command
import dev.ice.config.Config
import dev.ice.data.PartyTracker
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.features.CommandKeybinds
import dev.ice.features.CropBreakMute
import dev.ice.features.PestProfitTracker
import dev.ice.features.ExperimentsSolver
import dev.ice.features.Features
import dev.ice.features.GardenWarps
import dev.ice.features.MineshaftCorpseAnnounce
import dev.ice.features.PetCandyDisplay
import dev.ice.features.SlayerHighlight
import dev.ice.gui.ConfigScreen
import dev.ice.gui.PositionEditorScreen
import dev.ice.gui.ProfitScreen
import dev.ice.render.HitboxRenderer
import dev.ice.render.HudRenderer
import dev.ice.utils.Chat
import dev.ice.utils.SoundDebug
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.command.v2.ClientCommands
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.resources.Identifier

/**
 * ICE — точка входа мода.
 *
 * Логика функций перенесена из SkyHanni (https://github.com/SkyHanniStudios/SkyHanni, LGPL-2.1):
 *  - FarmingFortuneDisplay.kt  -> features/FarmingFortuneDisplay.kt
 *  - pests/PestFinder.kt       -> features/PestDisplay.kt
 *  - pests/PestSpawnTimer.kt   -> features/PestCooldownDisplay.kt
 *  - GuiPositionEditor.kt      -> gui/PositionEditorScreen.kt
 *  - GardenWarpCommands.kt     -> features/GardenWarps.kt (только горячие клавиши)
 *  - CorpseFinder/PartyApi     -> features/MineshaftCorpseAnnounce.kt, data/PartyTracker.kt
 * Вместо собственной шины событий SkyHanni используются события Fabric API и опрос таб-листа/скорборда.
 */
object Ice : ClientModInitializer {
    const val MOD_ID = "ice"

    val mc: Minecraft get() = Minecraft.getInstance()

    private var pendingScreen: Screen? = null
    private var lastLevel: ClientLevel? = null
    private var ticks = 0

    override fun onInitializeClient() {
        Config.load()
        // Profile viewer (PV build): sharp big item icons
        if (dev.ice.features.pv.PvApi.enabled) dev.ice.render.BigItems.register()

        HudElementRegistry.attachElementBefore(
            VanillaHudElements.SLEEP,
            Identifier.fromNamespaceAndPath(MOD_ID, "hud"),
        ) { context, _ -> HudRenderer.renderAll(context) }

        HitboxRenderer.register()
        dev.ice.features.Cosmetics.register()
        dev.ice.features.Updater.register()
        dev.ice.features.InventorySearch.register()
        dev.ice.features.ActivePetHighlight.register()
        ExperimentsSolver.register()
        PetCandyDisplay.register()
        CropBreakMute.register()
        PestProfitTracker.register()
        dev.ice.features.Meow.register()
        dev.ice.features.TrapperQuestAccept.register()
        dev.ice.features.FloorDropHighlight.register()
        dev.ice.render.InventoryHud.add(dev.ice.features.SlayerProfitTracker)
        dev.ice.render.InventoryHud.add(dev.ice.features.FishingProfitTracker)
        dev.ice.render.InventoryHud.add(dev.ice.features.CrystalNucleusTracker)
        dev.ice.render.InventoryHud.add(dev.ice.features.SackDisplay)
        dev.ice.render.InventoryHud.add(dev.ice.features.HuntingBoxValue)
        dev.ice.render.InventoryHud.register()
        dev.ice.features.ExperimentsProfitTracker.register()
        dev.ice.features.DungeonProfitTracker.register()
        dev.ice.features.KuudraProfitTracker.register()
        dev.ice.features.BeaconSolver.register()
        dev.ice.features.DnaAnalyzerSolver.register()
        dev.ice.features.MousematHelper.register()
        dev.ice.features.VisitorRewardBlock.register()
        dev.ice.features.MiningQoL.register()
        dev.ice.features.UbikCube.register()

        ClientTickEvents.END_CLIENT_TICK.register { onTick() }
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents.CLIENT_STOPPING.register { Config.flushNow() }

        // Hide Sack messages / Maddox Hider: the message is read here and then not shown
        // (a hidden message doesn't reach GAME)
        ClientReceiveMessageEvents.ALLOW_GAME.register { message, overlay ->
            if (overlay) return@register !(Config.data.slayer.slayers.hideDaggerMessages && dev.ice.features.SlayerQoL.shouldHideDaggerTitle(message.string))
            val text = message.string
            val hideSack = Config.misc.hideSackMessages && text.startsWith("[Sacks]")
            val hideMaddox = !hideSack && runCatching { dev.ice.features.MaddoxHider.shouldHide(SkyBlockData.stripColor(text)) }.getOrDefault(false)
            // Tree Gifts hider keeps track of the block on every message (so it's always asked)
            val hideGift = runCatching { dev.ice.features.TreeGiftHider.shouldHide(message) }.getOrDefault(false)
            val hideKuudra = runCatching { dev.ice.features.KuudraMessageHider.shouldHide(SkyBlockData.stripColor(text)) }.getOrDefault(false)
            val hideCatch = runCatching { dev.ice.features.SeaCreatureFeatures.shouldHide(SkyBlockData.stripColor(text)) }.getOrDefault(false)
            val hideDungeon = runCatching { dev.ice.features.DungeonQoL.shouldHide(SkyBlockData.stripColor(text)) }.getOrDefault(false)
            val hideCombo = Config.misc.hideKillCombo && isKillCombo(text) ||
                runCatching { dev.ice.features.EventMessageHider.shouldHide(SkyBlockData.stripColor(text)) }.getOrDefault(false)
            val hideChef = Config.farming.hideFeastChef && SkyBlockData.stripColor(text).trimStart().startsWith("[NPC] Feast Chef Ted")
            val hideDagger = Config.data.slayer.slayers.hideDaggerMessages && isDaggerMessage(SkyBlockData.stripColor(text).trim())
            if (!hideSack && !hideMaddox && !hideGift && !hideKuudra && !hideCatch && !hideDungeon && !hideCombo && !hideChef && !hideDagger) return@register true
            runCatching { dev.ice.features.SlayerProfitTracker.onChatComponent(message) }
            runCatching { dev.ice.features.FishingProfitTracker.onChatComponent(message) }
            runCatching { dev.ice.features.SackDisplay.onChatComponent(message) }
            runCatching { dev.ice.features.ScathaMining.onChatComponent(message) }
            onChat(message.string)
            false
        }
        ClientReceiveMessageEvents.GAME.register { message, overlay ->
            if (!overlay) {
                runCatching { dev.ice.features.SlayerProfitTracker.onChatComponent(message) }
                runCatching { dev.ice.features.FishingProfitTracker.onChatComponent(message) }
                runCatching { dev.ice.features.CrystalNucleusTracker.onChatComponent(message) }
                runCatching { dev.ice.features.SackDisplay.onChatComponent(message) }
                runCatching { dev.ice.features.TrapperQuestAccept.onChatComponent(message) }
                runCatching { dev.ice.features.ScathaMining.onChatComponent(message) }
                runCatching { dev.ice.features.RareDrops.onChatComponent(message) }
                onChat(message.string)
            }
        }

        ClientCommandRegistrationCallback.EVENT.register { dispatcher, _ ->
            dispatcher.register(
                ClientCommands.literal("ice")
                    .executes {
                        openScreen(ConfigScreen(null))
                        Command.SINGLE_SUCCESS
                    }
                    .then(
                        ClientCommands.literal("sound").executes {
                            openScreen(dev.ice.gui.SoundsScreen(null))
                            Command.SINGLE_SUCCESS
                        },
                    )
                    .then(
                        ClientCommands.literal("perf").executes {
                            dev.ice.utils.Perf.start()
                            Command.SINGLE_SUCCESS
                        },
                    )
                    .then(
                        ClientCommands.literal("hud").executes {
                            openScreen(PositionEditorScreen(null))
                            Command.SINGLE_SUCCESS
                        },
                    )
                    .then(
                        ClientCommands.literal("requeue").then(
                            ClientCommands.literal("cancel").executes {
                                dev.ice.features.Requeue.cancel()
                                Command.SINGLE_SUCCESS
                            },
                        ),
                    )
                    .then(
                        ClientCommands.literal("update").executes {
                            dev.ice.features.Updater.command()
                            Command.SINGLE_SUCCESS
                        },
                    )
                    .then(dev.ice.features.PosMsgCommand.build())
                    .then(dev.ice.features.WaypointCommand.build()),
            )
            // /ice testsounds (beta only): 30 s of the sounds around in chat, for finding sound names
            if (dev.ice.features.Updater.buildChannel == "beta") {
                dispatcher.register(
                    ClientCommands.literal("ice").then(
                        ClientCommands.literal("testsounds").executes {
                            SoundDebug.start()
                            Command.SINGLE_SUCCESS
                        },
                    ),
                )
            }
            // /pv [name] - profile viewer (personal build only)
            if (dev.ice.features.pv.PvApi.enabled) {
                dispatcher.register(
                    ClientCommands.literal("pv")
                        .executes {
                            dev.ice.features.pv.PvApi.open(null)
                            Command.SINGLE_SUCCESS
                        }
                        .then(
                            ClientCommands.argument("name", com.mojang.brigadier.arguments.StringArgumentType.word()).executes { c ->
                                dev.ice.features.pv.PvApi.open(com.mojang.brigadier.arguments.StringArgumentType.getString(c, "name"))
                                Command.SINGLE_SUCCESS
                            },
                        ),
                )
            }
            // /profit - Profit Trackers menu (Session / Total and reset are in the menu)
            dispatcher.register(
                ClientCommands.literal("profit")
                    .executes {
                        openScreen(ProfitScreen(null))
                        Command.SINGLE_SUCCESS
                    }
            )
        }
    }

    /** Экран открывается на следующем тике, иначе его сразу закроет закрывающийся чат. */
    fun openScreen(screen: Screen?) {
        pendingScreen = screen
    }

    private fun onTick() {
        Config.tick()
        if (ticks % 20 == 0) runCatching { dev.ice.utils.Sounds.cleanup() }
        dev.ice.render.HitboxRenderer.measureTexts()
        // Price Tooltip: prices ready (both refresh themselves only every few minutes)
        if (Config.inventory.priceTooltip.enabled) {
            dev.ice.data.PriceData.tick()
            if (Config.inventory.priceTooltip.showLowestBin) dev.ice.data.AuctionData.tick()
        }
        pendingScreen?.let {
            pendingScreen = null
            mc.gui.setScreen(it)
        }

        val level = mc.level
        if (level !== lastLevel) {
            lastLevel = level
            SkyBlockData.onWorldChange()
            // Hypixel's resource pack (item models) can change with the server
            dev.ice.data.NeuItems.clearBuilt()
            dev.ice.utils.ItemIcons.clearResolved()
            // Tab Autocomplete: item names and the NEU lists ready before the first Tab
            if (Config.misc.tabComplete) {
                dev.ice.data.PriceData.tick()
                dev.ice.data.NeuItems.constant("sacks")
                dev.ice.data.NeuItems.constant("abiphone")
            }
            PestTracker.onWorldChange()
            MineshaftCorpseAnnounce.onWorldChange()
            SlayerHighlight.onWorldChange()
            Features.listeners.forEach { it.onWorldChange() }
        }
        if (mc.player == null) return

        ticks++
        val perf = dev.ice.utils.Perf
        perf.tick()
        perf.measure("tick: Experiments Solver") { ExperimentsSolver.onTick() }
        perf.measure("tick: Garden keybinds") {
            GardenWarps.onTick()
            dev.ice.features.GardenKeybinds.onTick()
        }
        perf.measure("tick: Command keybinds") { CommandKeybinds.onTick() }
        perf.measure("tick: Slayer hitboxes (scan)") { SlayerHighlight.onTick(ticks) }
        perf.measure("tick: Mineshaft corpses") { MineshaftCorpseAnnounce.onTick() }
        if (ticks % 5 == 0) {
            perf.measure("read tab list + scoreboard") { SkyBlockData.update() }
            perf.measure("data: Pest tracker") { PestTracker.onDataUpdate() }
            perf.measure("data: Mineshaft announce") { MineshaftCorpseAnnounce.onDataUpdate() }
            Features.listeners.forEach { l -> if (perf.running) perf.measure("data: " + l.javaClass.simpleName) { l.onDataUpdate() } else l.onDataUpdate() }
        }
        Features.listeners.forEach { l -> if (perf.running) perf.measure("tick: " + l.javaClass.simpleName) { l.onTick(ticks) } else l.onTick(ticks) }
    }

    private fun onChat(message: String) = dev.ice.utils.Perf.measure("chat messages") {
        try {
            val clean = SkyBlockData.stripColor(message)
            PestProfitTracker.onRawChat(message)
            PartyTracker.onChat(clean)
            PestTracker.onChat(clean)
            Features.listeners.forEach { it.onChat(clean) }
        } catch (e: Exception) {
            Chat.error("Error while handling a chat message: ${e.message}")
        }
    }

    /** Misc -> Chat -> Grandma wolf hider (SkyHanni ChatFilter killComboPatterns): "+5 Kill Combo +3% ✯ Magic Find",
     *  "+175 Kill Combo", "Your Kill Combo has expired! You reached a 32 Kill Combo!". */
    private val killComboGain = Regex("^\\+[\\d,]+ Kill Combo(?: .*)?$")
    private val killComboEnd = Regex("^Your Kill Combo has expired! You reached a [\\d,.]+ Kill Combo!$")

    /** Hypixel's Inferno Demonlord dagger alerts (SkyHanni BlazeSlayerDaggerHelper). */
    private val daggerAttunement = Regex("^Strike using the (?:ASHEN|SPIRIT|CRYSTAL|AURIC) attunement on your dagger!$")

    private fun isDaggerMessage(text: String) = daggerAttunement.matches(text) || text == "Your hit was reduced by Hellion Shield!"

    private fun isKillCombo(raw: String): Boolean {
        if (!raw.contains("Kill Combo")) return false
        val text = SkyBlockData.stripColor(raw).trim()
        return killComboGain.matches(text) || killComboEnd.matches(text)
    }
}
