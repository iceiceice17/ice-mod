package dev.ice.features

import dev.ice.config.Position
import net.minecraft.world.item.ItemStack

/** Одна строка HUD: текст с §-кодами и необязательная иконка предмета слева (как Renderable.horizontal(item, text)). */
data class HudLine(
    val text: String,
    val icon: ItemStack? = null,
    /** Item icons drawn after [text] (e.g. contest crops), then [suffix]. */
    val icons: List<ItemStack> = emptyList(),
    val suffix: String = "",
    /** Index in [icons] that gets a gold underline (boosted crop), -1 = none. */
    val highlight: Int = -1,
    /** Small item icon (9 px) in front of the text; the line stays as high as a text line (profit trackers). */
    val smallIcon: ItemStack? = null,
)

/** Tick / chat / world events (замена @HandleEvent из SkyHanni). */
interface Listener {
    fun onTick(ticks: Int) {}
    fun onDataUpdate() {}
    fun onChat(message: String) {}
    fun onWorldChange() {}
}

/** Общий интерфейс для перемещаемых элементов HUD — замена @SkyHanniModule + @HandleEvent. */
interface HudFeature : Listener {
    /** Название в редакторе позиций. */
    val label: String

    val position: Position
    val defaultPosition: Position

    fun isEnabled(): Boolean

    /** Строки, которые нужно нарисовать сейчас. Пустой список — элемент скрыт. */
    fun lines(): List<HudLine>

    /** Строки-заглушки для редактора позиций, когда реальных данных нет. */
    fun previewLines(): List<HudLine>

    /** Shown in the HUD editor (/ice hud) only while the feature is turned on in the settings. */
    fun shownInEditor(): Boolean = true
}

object Features {
    val all: List<HudFeature> = listOf(FarmingFortuneDisplay, PestDisplay, PestCooldownDisplay, SprayonatorDisplay, FarmingEventsDisplay, PestProfitTracker, SlayerProfitTracker, ExperimentsProfitTracker, FirePillarDisplay, MouseLock, SackDisplay, HuntingBoxValue, ScathaMining, SeaCreatureFeatures, DungeonTitles, FishingProfitTracker, CrystalNucleusTracker, UbikCube, DeployableDisplay, SafariShardChecklist, LassoDisplay, VisitorHud, BaitDisplay)

    /** Everything that gets tick / chat / world events (Dungeon Profit Tracker has no HUD, only /profit). */
    val listeners: List<Listener> = all + DungeonProfitTracker + KuudraProfitTracker + SlayerQoL + MiningQoL + CorpseProfitTracker + ChatCommands + Welcome + CorpseHighlight + TrapperSolver + FloorDropHighlight + HideonHighlight + PositionalMessages + BeaconSolver + DnaAnalyzerSolver + Hotspots + RareDrops + GardenRain + CustomHighlight + DungeonQoL + MetalDetectorSolver + ChatNotify + StructureFinder + NametagOcclusion + HideyhoFinder + RockmiteFinder + Requeue + OrderedWaypoints + BeeFinder + DuplicoFinder + SparklingAlert + LeapMessage + KuudraTheme + dev.ice.utils.ItemGainGuard
}
