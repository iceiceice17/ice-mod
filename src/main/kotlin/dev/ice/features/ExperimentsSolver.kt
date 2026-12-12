package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import java.util.Collections
import java.util.WeakHashMap

/**
 * Experimentation Table helper, ported from SkyHanni:
 *  - Chronomatron / Ultrasequencer: ExperimentsAddonsHelper (highlight next click, prevent misclicks);
 *  - Superpairs: SuperPairsItemVisibility + SuperpairHighlight (keep revealed items visible, highlight pairs).
 *
 * Only reads the open container and draws on screen; misclick prevention just cancels the local click.
 */
object ExperimentsSolver {
    private val config get() = Config.experiments

    private enum class Phase { READ, REPLICATE }

    private enum class Type { CHRONOMATRON, ULTRASEQUENCER, SUPERPAIRS }

    private const val ROUND_STATUS_SLOT = 4
    private const val PHASE_STATUS_SLOT = 49

    // ---- Patterns (SkyHanni ExperimentationTableApi / ExperimentsAddonsHelper, without colour codes) ----
    private val titlePattern = Regex("(?<type>Chronomatron|Ultrasequencer|Superpairs) \\(.+\\)")
    private val roundPattern = Regex("Round: (?<round>\\d+)")
    private val replicatePhasePattern = Regex("Timer: \\d+s")
    private const val READ_PHASE_TEXT = "Remember the pattern!"

    /** "?", "Click any button!", "Click a second button!", "Next button is instantly rewarded!" */
    private val unknownSuperpairsPattern = Regex("\\?|(?:Click a(?: seco)?n[dy]|Next) button(?: is instantly rewarded)?!?")

    /** Lit Chronomatron items are stained terracotta (SkyHanni checks the item id for *_terracotta). */
    private val terracotta: Set<Item> by lazy {
        setOf(Items.TERRACOTTA) + Items.DYED_TERRACOTTA.asList() // 26.3: dyed terracotta is a ColorCollection
    }

    // ---- State ----
    private var currentTitle: String? = null
    private var type: Type? = null
    private var phase: Phase? = null

    private val chronoData = mutableListOf<String>()
    private val chronoProgress = mutableListOf<String>()
    private var chronoRound = 0
    private var chronoSequenceIndex = 0
    private var chronoHasBeenEmpty = true

    private val ultraData = mutableListOf<Int>()
    private val ultraProgress = mutableListOf<Int>()
    private var ultraRound = 0

    /** Superpairs: slot -> item that was revealed there. */
    private val uncovered = HashMap<Int, ItemStack>()

    private val hookedScreens: MutableSet<Screen> = Collections.newSetFromMap(WeakHashMap())

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hookedScreens.add(screen)) return@register
            ScreenEvents.afterBackground(screen).register { s, graphics, _, _, _ -> dev.ice.utils.Perf.measure("menu: experiments") { drawHighlights(s, graphics) } }
            ScreenEvents.afterExtract(screen).register { s, graphics, _, _, _ -> dev.ice.utils.Perf.measure("menu: experiments") { drawOverlays(s, graphics) } }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event -> allowClick(s, event.x(), event.y()) }
        }
    }

    private fun reset() {
        phase = null
        chronoData.clear(); chronoProgress.clear()
        chronoRound = 0; chronoSequenceIndex = 0; chronoHasBeenEmpty = true
        ultraData.clear(); ultraProgress.clear(); ultraRound = 0
        uncovered.clear()
        wasUnknown.clear()
    }

    // ---------------- Reading (every tick, like InventoryUpdatedEvent) ----------------

    fun onTick() {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*>
        val title = screen?.let { SkyBlockData.stripColor(it.title.string).trim() }
        if (title != currentTitle) {
            // Same experiment keeps its data across title changes only if the type stays the same
            val newType = title?.let { titlePattern.matchEntire(it)?.groups?.get("type")?.value }?.let { Type.valueOf(it.uppercase()) }
            if (newType != type) reset()
            type = newType
            currentTitle = title
        }
        if (screen == null || type == null) return

        val items = chestItems(screen)
        when (type) {
            Type.CHRONOMATRON, Type.ULTRASEQUENCER -> {
                if (!config.addonsEnabled) return
                val oldPhase = phase
                phase = readPhase(items) ?: return
                if (type == Type.CHRONOMATRON) readChronomatron(items, oldPhase) else readUltrasequencer(items)
            }
            Type.SUPERPAIRS -> readSuperpairs(items)
            null -> {}
        }
    }

    private fun chestItems(screen: AbstractContainerScreen<*>): Map<Int, ItemStack> {
        val slots = screen.menu.slots
        val chestSize = (slots.size - 36).coerceAtLeast(0)
        val map = HashMap<Int, ItemStack>()
        bypassReplace = true
        try {
            for (i in 0 until chestSize) {
                val stack = slots[i].item
                if (!stack.isEmpty) map[i] = stack
            }
        } finally {
            bypassReplace = false
        }
        return map
    }

    /** While true, MixinSimpleContainer returns the real items (our own reading). */
    private var bypassReplace = false

    /**
     * SkyHanni SuperPairsItemVisibility (ReplaceItemEvent): an uncovered Superpairs card that Hypixel
     * hid again is shown as the real item - icon AND tooltip. Called from MixinSimpleContainer.getItem.
     */
    @JvmStatic
    fun replaceItem(original: ItemStack, slot: Int): ItemStack {
        if (bypassReplace || type != Type.SUPERPAIRS) return original
        if (!config.addonsEnabled || !config.superpairsKeepVisible) return original
        if (mc.gui.screen() !is AbstractContainerScreen<*>) return original
        val replacement = uncovered[slot] ?: return original
        if (!unknownSuperpairsPattern.matches(name(original))) return original
        return replacement
    }

    private fun name(stack: ItemStack) = SkyBlockData.stripColor(stack.hoverName.string).trim()

    private fun readPhase(items: Map<Int, ItemStack>): Phase? {
        val phaseName = items[PHASE_STATUS_SLOT]?.let { name(it) } ?: return null
        return when {
            replicatePhasePattern.matches(phaseName) -> Phase.REPLICATE
            phaseName == READ_PHASE_TEXT -> Phase.READ
            else -> null
        }
    }

    /** Port of ExperimentsAddonsHelper.readNextChronomatron (colours are compared by item name). */
    private fun readChronomatron(items: Map<Int, ItemStack>, oldPhase: Phase?) {
        chronoRound = items[ROUND_STATUS_SLOT]?.let { roundPattern.matchEntire(name(it))?.groups?.get("round")?.value?.toIntOrNull() } ?: return
        val hypixelSize = chronoData.size
        val userSize = chronoProgress.size

        val activeColors = items.values.filter { it.item in terracotta }.map { name(it) }.filter { it.isNotEmpty() }.distinct()

        chronoHasBeenEmpty = if (activeColors.isEmpty()) true
        else if (!chronoHasBeenEmpty) return
        else false

        val clickedColor = activeColors.firstOrNull { color ->
            val expected = chronoData.getOrNull(chronoSequenceIndex)
            expected == null || color == expected
        } ?: return

        val shouldReadLastReplicate = oldPhase == Phase.READ || hypixelSize < chronoRound
        val isReadingReady = oldPhase == null || oldPhase == Phase.READ
        val shouldNotReadYet = when (phase) {
            Phase.REPLICATE -> !shouldReadLastReplicate
            Phase.READ -> !isReadingReady
            else -> userSize < hypixelSize
        }
        if (shouldNotReadYet) return

        if (chronoSequenceIndex == hypixelSize) {
            chronoData.add(clickedColor)
            chronoSequenceIndex = 0
            chronoProgress.clear()
        } else {
            chronoSequenceIndex++
        }
    }

    /** Port of ExperimentsAddonsHelper.readUltrasequencer: numbered items give the click order. */
    private fun readUltrasequencer(items: Map<Int, ItemStack>) {
        val ordered = items.mapNotNull { (slot, stack) ->
            val number = name(stack).toIntOrNull() ?: return@mapNotNull null
            ultraRound = maxOf(ultraRound, number)
            number to slot
        }.sortedBy { it.first }

        val isOld = ultraRound != ordered.size
        val alreadyKnown = ultraData.size == ordered.size
        if (isOld || alreadyKnown) return

        ultraData.clear()
        ultraProgress.clear()
        ultraData.addAll(ordered.map { it.second })
    }

    private fun readSuperpairs(items: Map<Int, ItemStack>) {
        for ((slot, stack) in items) {
            val n = name(stack)
            if (n.isEmpty() || unknownSuperpairsPattern.matches(n)) continue
            if (slot == PHASE_STATUS_SLOT) continue
            // Only remember slots that were a hidden card before (or are already remembered)
            if (slot !in uncovered && !wasUnknown.contains(slot)) continue
            uncovered[slot] = stack.copy()
        }
        for ((slot, stack) in items) {
            if (unknownSuperpairsPattern.matches(name(stack))) wasUnknown.add(slot)
        }
    }

    private val wasUnknown = HashSet<Int>()

    // ---------------- Clicks ----------------

    /** When the last click of the round was made. */
    private var finishedAt = 0L

    /**
     * The round was just finished (up to 1.5 s ago): extra clicks are blocked until Hypixel starts the next round.
     * Later than that clicks are let through, so a misread round can never lock the menu.
     */
    private fun justFinished() = System.currentTimeMillis() - finishedAt < 1_500

    private fun allowClick(screen: Screen, mouseX: Double, mouseY: Double): Boolean {
        if (!config.addonsEnabled || phase != Phase.REPLICATE) return true
        val container = screen as? AbstractContainerScreen<*> ?: return true
        val slotIndex = slotAt(container, mouseX, mouseY) ?: return true
        val chestSize = (container.menu.slots.size - 36).coerceAtLeast(0)
        if (slotIndex >= chestSize) return true
        val stack = container.menu.slots[slotIndex].item

        when (type) {
            Type.CHRONOMATRON -> {
                if (chronoData.isEmpty()) return true
                // Round already done: Hypixel hasn't switched to the next round yet (a tick + ping). A fast extra click
                // here would count as a wrong one, so it is blocked too
                if (chronoProgress.size >= chronoData.size) return !(config.preventMisclicks && justFinished())
                val expected = chronoData[chronoProgress.size]
                val clicked = name(stack)
                if (clicked != expected) return !config.preventMisclicks
                chronoProgress.add(clicked)
                if (chronoProgress.size == chronoData.size) finishedAt = System.currentTimeMillis()
            }
            Type.ULTRASEQUENCER -> {
                if (ultraData.isEmpty()) return true
                if (ultraProgress.size >= ultraData.size) return !(config.preventMisclicks && justFinished())
                if (slotIndex != ultraData[ultraProgress.size]) return !config.preventMisclicks
                ultraProgress.add(slotIndex)
                if (ultraProgress.size == ultraData.size) finishedAt = System.currentTimeMillis()
            }
            else -> {}
        }
        return true
    }

    // ---------------- Drawing ----------------

    /** Next-click highlight (Chronomatron / Ultrasequencer). */
    private const val HIGHLIGHT = 0x9955FF55.toInt()

    private fun drawHighlights(screen: Screen, g: GuiGraphicsExtractor) {
        val container = screen as? AbstractContainerScreen<*> ?: return
        when (type) {
            Type.CHRONOMATRON -> if (config.addonsEnabled && config.highlightNextClick && phase == Phase.REPLICATE && chronoRound >= 1) {
                val next = chronoData.getOrNull(chronoProgress.size)
                val nextNext = chronoData.getOrNull(chronoProgress.size + 1)
                forEachChestSlot(container) { _, slot ->
                    val n = name(slot.item)
                    when {
                        next != null && n == next -> fillSlot(g, container, slot, HIGHLIGHT)
                        nextNext != null && n == nextNext -> fillSlot(g, container, slot, withAlpha(HIGHLIGHT, (HIGHLIGHT ushr 24) / 2))
                    }
                }
            }
            Type.ULTRASEQUENCER -> if (config.addonsEnabled && config.highlightNextClick && phase == Phase.REPLICATE && ultraRound >= 1) {
                remainingUltra().forEachIndexed { order, slotIndex ->
                    val slot = container.menu.slots.getOrNull(slotIndex) ?: return@forEachIndexed
                    val color = if (order == 0) HIGHLIGHT
                    else withAlpha(HIGHLIGHT, (HIGHLIGHT ushr 24) / order)
                    fillSlot(g, container, slot, color)
                }
            }
            else -> {}
        }
    }

    private fun drawOverlays(screen: Screen, g: GuiGraphicsExtractor) {
        val container = screen as? AbstractContainerScreen<*> ?: return
        val (left, top) = origin(container) ?: return
        when (type) {
            Type.ULTRASEQUENCER -> if (config.addonsEnabled && config.showUltrasequencerNumbers && phase == Phase.REPLICATE) {
                // SkyHanni swaps the hidden items back to the numbered dyes; here the order number is drawn on the slot
                val remaining = remainingUltra()
                remaining.forEach { slotIndex ->
                    val slot = container.menu.slots.getOrNull(slotIndex) ?: return@forEach
                    val number = "${ultraData.indexOf(slotIndex) + 1}"
                    g.text(mc.font, number, left + slot.x + 17 - mc.font.width(number), top + slot.y + 9, -1, true)
                }
            }
            else -> {}
        }
    }

    private fun remainingUltra(): List<Int> = ultraData.filterIndexed { i, _ -> i > ultraProgress.size - 1 }

    private inline fun forEachChestSlot(container: AbstractContainerScreen<*>, action: (Int, Slot) -> Unit) {
        val slots = container.menu.slots
        val chestSize = (slots.size - 36).coerceAtLeast(0)
        for (i in 0 until chestSize) action(i, slots[i])
    }

    private fun fillSlot(g: GuiGraphicsExtractor, container: AbstractContainerScreen<*>, slot: Slot, color: Int) {
        val (left, top) = origin(container) ?: return
        val x = left + slot.x
        val y = top + slot.y
        g.fill(x, y, x + 16, y + 16, color)
    }

    private fun withAlpha(color: Int, alpha: Int) = (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)

    private fun slotAt(container: AbstractContainerScreen<*>, mouseX: Double, mouseY: Double): Int? {
        val (left, top) = origin(container) ?: return null
        val slots = container.menu.slots
        for (i in slots.indices) {
            val slot = slots[i]
            val x = left + slot.x
            val y = top + slot.y
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) return i
        }
        return null
    }

    // leftPos/topPos are protected in AbstractContainerScreen; read them by reflection (no access widener)
    private val leftField by lazy { field("leftPos") }
    private val topField by lazy { field("topPos") }

    private fun field(name: String) = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()

    private fun origin(container: AbstractContainerScreen<*>): Pair<Int, Int>? {
        val left = leftField?.getInt(container) ?: return null
        val top = topField?.getInt(container) ?: return null
        return left to top
    }
}
