package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.KeyUtils
import dev.ice.utils.Sounds
import dev.ice.utils.now
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack

/**
 * Foraging -> Beacon Solver (port of SkyHanni ForagingBeaconSolver, without its HUD), Galatea / Torrhus Canyon:
 * menus "Tune Frequency" / "Upgrade Signal Strength". The reference beacon (slots 10..16) moves with a color,
 * a speed and a note pitch; yours has to match it.
 *  - color: the stained glass pane in the reference row; speed: how many ticks the reference pane needs per slot;
 *    pitch: the "block.note_block.bass" sound the reference plays (3 of the last 6 the same);
 *  - the Color / Speed / Pitch buttons (46 / 48 / 50, 9 slots higher for the normal beacon while upgrading) get
 *    the number of clicks still needed, a correct one is highlighted green;
 *  - Prevent over-clicking: a click on a button that is already right is cancelled (hold Ctrl to click anyway).
 * Upgrade Signal Strength has a second, enchanted (glinting) beacon tuned the same way.
 * Beacon ready alert: title when the Moonglade Beacon tab widget says "Cooldown: AVAILABLE" (once per 9 minutes).
 */
object BeaconSolver : Listener {
    private val config get() = Config.data.foraging.beacon

    private fun onIsland(): Boolean {
        val island = SkyBlockData.currentIsland ?: return false
        return island.equals("Galatea", true) || island.equals("Moonglade Marsh", true) || island.equals("Torrhus Canyon", true)
    }

    private val inventoryName = Regex("^(?<upgrade>Upgrade Signal Strength)|Tune Frequency$")
    private val colorLore = Regex("Current color: (?<color>[\\w ]+)")
    private val speedLore = Regex("Current speed: (?<speed>\\d+)")
    private val pitchLore = Regex("Current pitch: (?<pitch>\\w+)")

    enum class BeaconColor {
        WHITE, ORANGE, MAGENTA, LIGHT_BLUE, YELLOW, LIME, PINK, CYAN, PURPLE, BLUE, BROWN, GREEN, RED;

        val displayName = name.lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        val item: Item by lazy { BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("minecraft", name.lowercase() + "_stained_glass_pane")) }
    }

    /** Ticks per slot of each speed (1..5). */
    enum class BeaconSpeed(val ticks: Int, val gui: Int) {
        SPEED_1(52, 1), SPEED_2(42, 2), SPEED_3(32, 3), SPEED_4(22, 4), SPEED_5(12, 5);

        companion object {
            fun closest(ticks: Double) = entries.minBy { Math.abs(it.ticks - ticks) }
        }
    }

    enum class BeaconPitch(val display: String, val pitch: Float) {
        LOW("Low", 0.0952381f), NORMAL("Normal", 0.7936508f), HIGH("High", 1.4920635f);
    }

    private const val COLOR_SLOT = 46
    private const val SPEED_SLOT = 48
    private const val PITCH_SLOT = 50
    private val MATCH = 10..16
    private const val PITCH_MARGIN = 50L

    private fun colorOf(item: Item): BeaconColor? = BeaconColor.entries.firstOrNull { it.item == item }

    private fun lore(stack: ItemStack): List<String> =
        stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() }.orEmpty()

    /** Steps from [ours] to [ref] the short way round (negative = backwards). */
    private fun <E : Enum<E>> offset(ref: E?, ours: E?, size: Int): Int? {
        if (ref == null || ours == null) return null
        val o = ((ref.ordinal - ours.ordinal) + size) % size
        return if (o > size / 2) o - size else o
    }

    private class Tuning(val enchanted: Boolean, upgrading: Boolean) {
        private val shift = if (upgrading && !enchanted) -9 else 0
        val colorSlot = COLOR_SLOT + shift
        val speedSlot = SPEED_SLOT + shift
        val pitchSlot = PITCH_SLOT + shift

        var refColor: BeaconColor? = null
        var ourColor: BeaconColor? = null
        var refSpeed: BeaconSpeed? = null
        var ourSpeed: BeaconSpeed? = null
        var refPitch: BeaconPitch? = null
        var ourPitch: BeaconPitch? = null
        /** Time of the next expected pitch (0 = unknown). */
        var nextRefPitch = 0L
        var nextOurPitch = 0L
        val pitchBuffer = ArrayList<BeaconPitch>()
        var refSlot = MATCH.first
        var lastTick = 0
        val recentTicks = ArrayList<Int>()

        fun untilRef() = if (nextRefPitch == 0L) Long.MAX_VALUE else nextRefPitch - now()
        fun untilOurs() = if (nextOurPitch == 0L) Long.MAX_VALUE else nextOurPitch - now()

        fun handlePitch(pitch: BeaconPitch) {
            if (untilRef() > PITCH_MARGIN || untilRef() > untilOurs()) return
            if (pitchBuffer.size >= 6) pitchBuffer.removeAt(0)
            pitchBuffer += pitch
            if (pitchBuffer.distinct().size > 2) pitchBuffer.clear()
            if (pitchBuffer.size < 3) return
            refPitch = pitchBuffer.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
        }

        fun offsetFor(slot: Int): Int? = when (slot) {
            colorSlot -> offset(refColor, ourColor, BeaconColor.entries.size)
            speedSlot -> offset(refSpeed, ourSpeed, BeaconSpeed.entries.size)
            pitchSlot -> offset(refPitch, ourPitch, BeaconPitch.entries.size)
            else -> null
        }

        fun moved(slot: Int, ticks: Int, upgrading: Boolean) {
            if (slot == refSlot) return
            refSlot = slot
            val diff = (ticks - lastTick).takeIf { it > 0 } ?: return
            recentTicks += diff
            lastTick = ticks
            if (upgrading && recentTicks.size < 3) return
            // Median of the last 10, only values within 20 % of it
            val recent = recentTicks.takeLast(10)
            val sorted = recent.sorted()
            val median = if (sorted.size % 2 == 0) (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0 else sorted[sorted.size / 2].toDouble()
            val good = recent.filter { it.toDouble() in (median * 0.8)..(median * 1.2) }.takeIf { it.isNotEmpty() } ?: return
            val speed = BeaconSpeed.closest(good.average())
            refSpeed = speed
            nextRefPitch = now() + speed.ticks * 50L
        }
    }

    private var open = false
    private var upgrading = false
    private var normal = Tuning(false, false)
    private var enchantedTuning = Tuning(true, false)
    private var ticksInMenu = 0

    private fun active() = config.enabled && open && onIsland()

    override fun onTick(ticks: Int) {
        if (ticks % 20 == 0) checkBeaconReady()
        if (!config.enabled) {
            open = false
            return
        }
        val screen = mc.gui.screen() as? AbstractContainerScreen<*>
        val title = screen?.let { SkyBlockData.stripColor(it.title.string).trim() }
        val match = title?.let { inventoryName.find(it) }
        if (match == null) {
            open = false
        } else {
            if (!open) {
                open = true
                upgrading = match.groups["upgrade"] != null
                normal = Tuning(false, upgrading)
                enchantedTuning = Tuning(true, upgrading)
                ticksInMenu = 0
            }
            ticksInMenu++
            if (onIsland()) readMenu(screen)
        }
    }

    private fun readMenu(screen: AbstractContainerScreen<*>) {
        val slots = screen.menu.slots
        val size = (slots.size - 36).coerceAtLeast(0)
        for (i in 0 until size) {
            val stack = slots[i].item
            if (stack.isEmpty) continue
            val tuning = if (stack.hasFoil()) enchantedTuning else normal
            // The moving panes
            val color = colorOf(stack.item)
            if (color != null && i in MATCH) {
                tuning.refColor = color
                tuning.moved(i, ticksInMenu, upgrading)
            }
            // The buttons (only the normal set unless upgrading)
            for (t in listOf(normal, enchantedTuning)) {
                if (t.enchanted && !upgrading) continue
                when (i) {
                    t.colorSlot -> t.ourColor = colorLore.firstMatch(lore(stack))?.let { name -> BeaconColor.entries.firstOrNull { it.displayName.equals(name, true) } }
                    t.speedSlot -> {
                        val speed = speedLore.firstMatch(lore(stack))?.toIntOrNull()?.let { g -> BeaconSpeed.entries.firstOrNull { it.gui == g } }
                        if (speed != t.ourSpeed || t.nextOurPitch == 0L || t.nextOurPitch < now()) {
                            t.ourSpeed = speed
                            t.nextOurPitch = speed?.let { now() + it.ticks * 50L } ?: 0L
                        }
                    }
                    t.pitchSlot -> t.ourPitch = pitchLore.firstMatch(lore(stack))?.let { name -> BeaconPitch.entries.firstOrNull { it.display.equals(name, true) } }
                }
            }
        }
    }

    private fun Regex.firstMatch(lines: List<String>): String? =
        lines.firstNotNullOfOrNull { find(it)?.groupValues?.getOrNull(1) }

    /** From MixinClientPacketListener: every sound packet (game thread). */
    @JvmStatic
    fun onSound(path: String, pitch: Float) {
        if (!active() || path != "block.note_block.bass") return
        val p = BeaconPitch.entries.firstOrNull { it.pitch == pitch } ?: return
        if (upgrading) {
            listOf(normal, enchantedTuning)
                .filter { it.untilRef() <= PITCH_MARGIN && it.untilOurs() > it.untilRef() }
                .minByOrNull { it.untilRef() }?.handlePitch(p)
        } else {
            normal.handlePitch(p)
        }
    }

    private fun tunings() = if (upgrading) listOf(normal, enchantedTuning) else listOf(normal)

    private fun offsetFor(slot: Int): Int? = tunings().firstNotNullOfOrNull { it.offsetFor(slot) }

    // ---------------- Drawing / clicks ----------------

    fun register() {
        val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            ScreenEvents.afterBackground(screen).register { s, g, _, _, _ -> runCatching { drawHighlights(s, g) } }
            ScreenEvents.afterExtract(screen).register { s, g, _, _, _ -> runCatching { drawNumbers(s, g) } }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event -> !runCatching { blockClick(s, event.x(), event.y()) }.getOrDefault(false) }
        }
    }

    private fun drawHighlights(screen: Screen, g: GuiGraphicsExtractor) {
        if (!active()) return
        val container = screen as? AbstractContainerScreen<*> ?: return
        val left = leftField?.getInt(container) ?: return
        val top = topField?.getInt(container) ?: return
        for (t in tunings()) {
            for (slotIndex in listOf(t.colorSlot, t.speedSlot, t.pitchSlot)) {
                if (t.offsetFor(slotIndex) != 0) continue
                val slot = container.menu.slots.getOrNull(slotIndex) ?: continue
                g.fill(left + slot.x, top + slot.y, left + slot.x + 16, top + slot.y + 16, 0xC855FF55.toInt())
            }
        }
    }

    private fun drawNumbers(screen: Screen, g: GuiGraphicsExtractor) {
        if (!active()) return
        val container = screen as? AbstractContainerScreen<*> ?: return
        val left = leftField?.getInt(container) ?: return
        val top = topField?.getInt(container) ?: return
        for (t in tunings()) {
            for (slotIndex in listOf(t.colorSlot, t.speedSlot, t.pitchSlot)) {
                val offset = t.offsetFor(slotIndex)?.takeIf { it != 0 } ?: continue
                val slot = container.menu.slots.getOrNull(slotIndex) ?: continue
                val text = "§a$offset"
                g.text(mc.font, text, left + slot.x + 17 - mc.font.width(text), top + slot.y + 9, -1, true)
            }
        }
    }

    /** true = cancel the click (button already right, Prevent over-clicking). */
    private fun blockClick(screen: Screen, x: Double, y: Double): Boolean {
        if (!active() || !config.preventOverClicking || KeyUtils.ctrlHeld()) return false
        val container = screen as? AbstractContainerScreen<*> ?: return false
        val slot = DungeonProfitTracker.slotAt(container, x, y) ?: return false
        if (offsetFor(slot) != 0) return false
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.BEACON)
        TitleOverlay.show("§cOver-click Prevented", 1_000)
        return true
    }

    private val leftField by lazy { field("leftPos") }
    private val topField by lazy { field("topPos") }

    private fun field(name: String) = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()

    // ---------------- Beacon ready alert ----------------

    private var lastAlert = 0L

    private fun checkBeaconReady() {
        if (!config.readyAlert || !onIsland() || now() - lastAlert < 9 * 60_000L) return
        val lines = SkyBlockData.tabLines
        val start = lines.indexOfFirst { it.contains("Moonglade Beacon") }.takeIf { it >= 0 } ?: return
        val ready = lines.drop(start + 1).take(6).any { it.trim() == "Cooldown: AVAILABLE" }
        if (!ready) return
        lastAlert = now()
        TitleOverlay.show("§aBeacon Ready", 2_000)
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.BEACON)
    }

    override fun onWorldChange() {
        open = false
    }
}
