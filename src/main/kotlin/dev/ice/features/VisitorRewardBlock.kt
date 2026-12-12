package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.data.VisitorRewards
import dev.ice.utils.KeyUtils
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/**
 * Port of SkyHanni VisitorRewardWarning "Block Refusing Reward" + "Block Refusing Brass" (Farming -> Visitor):
 * in a Garden visitor menu, "Refuse Offer" can't be clicked while the offer has one of the selected rare rewards,
 * or (Brass, the Garden currency that was Copper) while it pays the set coins per Brass or less (the required
 * items at Bazaar sell offer price / the Brass reward).
 * Press Shift to unlock it for 3 seconds, then click normally. The refuse button is greyed out and
 * "Accept Offer" gets a green outline, like in SkyHanni.
 */
object VisitorRewardBlock {
    private val config get() = Config.farming.visitorRewards

    /** Visitor menu slots (SkyHanni VisitorApi.ACCEPT_SLOT / REFUSE_SLOT). */
    private const val ACCEPT_SLOT = 29
    private const val REFUSE_SLOT = 33

    private fun shiftHeld() = KeyUtils.shiftHeld()

    /**
     * Hypixel ignores a Shift-click on "Refuse Offer" (it is a QUICK_MOVE click, SkyHanni skips those too),
     * so Shift only unlocks the button: it stays unlocked for [UNLOCK_TIME] after Shift is released,
     * then a normal click refuses. Nothing is sent to the server by the mod.
     */
    private const val UNLOCK_TIME = 3_000L
    private var lastShift = 0L

    private fun bypassHeld(): Boolean {
        if (shiftHeld()) lastShift = dev.ice.utils.now()
        return dev.ice.utils.now() - lastShift < UNLOCK_TIME
    }

    fun register() {
        val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            // Drawn with the background, under the items and tooltips (like SkyHanni's slot highlight),
            // so it doesn't depend on where the cursor is
            ScreenEvents.afterBackground(screen).register { s, graphics, _, _, _ ->
                runCatching { dev.ice.utils.Perf.measure("menu: visitor highlight") { draw(s, graphics) } }
            }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                !runCatching { shouldBlockClick(s, event.x(), event.y()) }.getOrDefault(false)
            }
        }
        ItemTooltipCallback.EVENT.register { stack, _, _, lines -> runCatching { dev.ice.utils.Perf.measure("tooltips") { addTooltip(stack, lines) } } }
    }

    private fun name(stack: ItemStack) = SkyBlockData.stripColor(stack.hoverName.string).trim()

    private fun lore(stack: ItemStack): List<String> =
        stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() }.orEmpty()

    /** The open visitor menu, or null. */
    private fun visitorMenu(screen: Screen?): AbstractContainerScreen<*>? {
        if (!config.blockRefusing && !config.blockCheapBrass || !SkyBlockData.inGarden) return null
        val container = screen as? AbstractContainerScreen<*> ?: return null
        val slots = container.menu.slots
        if (slots.size <= REFUSE_SLOT) return null
        if (name(slots[ACCEPT_SLOT].item) != "Accept Offer") return null
        if (name(slots[REFUSE_SLOT].item) != "Refuse Offer") return null
        return container
    }

    /** Selected rare rewards in the open offer (read from the "Rewards:" part of the Accept Offer lore). */
    private fun foundRewards(container: AbstractContainerScreen<*>): List<String> {
        if (!config.blockRefusing) return emptyList()
        val lore = lore(container.menu.slots[ACCEPT_SLOT].item)
        val start = lore.indexOfFirst { it.startsWith("Rewards") }
        if (start < 0) return emptyList()
        val selected = config.items
        val found = mutableListOf<String>()
        for (line in lore.drop(start + 1)) {
            if (line.isBlank()) break
            selected.firstOrNull { VisitorRewards.matches(it, line) }?.let { found += it }
        }
        return found
    }

    /** "+20 Brass" ("Copper" on old offers). */
    private val brassPattern = Regex("^\\+([\\d,]+) (?:Brass|Copper)\\b.*")
    /** "Enchanted Hay Bale x5" / "Wheat" in "Items Required:". */
    private val itemPattern = Regex("^(.+?)(?: x([\\d,]+))?$")

    /** Coins paid per Brass: the required items at Bazaar sell offer price / the Brass; null if unknown. */
    private fun coinsPerBrass(container: AbstractContainerScreen<*>): Double? {
        val lore = lore(container.menu.slots[ACCEPT_SLOT].item)
        val brass = lore.firstNotNullOfOrNull { brassPattern.matchEntire(it)?.groupValues?.get(1)?.replace(",", "")?.toIntOrNull() }
            ?.takeIf { it > 0 } ?: return null
        val start = lore.indexOfFirst { it.startsWith("Items Required") }
        if (start < 0) return null
        var total = 0.0
        for (line in lore.drop(start + 1)) {
            if (line.isBlank()) break
            val m = itemPattern.matchEntire(line) ?: return null
            val amount = m.groupValues[2].replace(",", "").toIntOrNull() ?: 1
            val id = dev.ice.data.PriceData.idForName(m.groupValues[1].trim())
            val price = dev.ice.data.PriceData.price(id, dev.ice.data.PriceData.Source.SELL_OFFER) ?: return null
            total += price * amount
        }
        return if (total > 0) total / brass else null
    }

    /** Why "Refuse Offer" is blocked: the rare rewards found / the coins per Brass; read once per offer item. */
    private class Reason(val rewards: List<String>, val perBrass: Double?) {
        val cheapBrass get() = config.blockCheapBrass && perBrass != null && perBrass <= config.coinsPerBrass
        val blocked get() = rewards.isNotEmpty() || cheapBrass
    }

    private var cachedStack: ItemStack? = null
    private var cachedSelection = 0
    private var cachedReason = Reason(emptyList(), null)

    private fun reason(container: AbstractContainerScreen<*>): Reason {
        val stack = container.menu.slots[ACCEPT_SLOT].item
        val selection = config.items.hashCode() * 31 + config.blockRefusing.hashCode()
        if (stack !== cachedStack || selection != cachedSelection) {
            cachedStack = stack
            cachedSelection = selection
            cachedReason = Reason(foundRewards(container), if (config.blockCheapBrass) coinsPerBrass(container) else null)
        }
        return cachedReason
    }

    private fun blocked(container: AbstractContainerScreen<*>) = reason(container).blocked

    private fun shouldBlockClick(screen: Screen, x: Double, y: Double): Boolean {
        val container = visitorMenu(screen) ?: return false
        if (slotAt(container, x, y) != REFUSE_SLOT) return false
        return !bypassHeld() && blocked(container)
    }

    private fun addTooltip(stack: ItemStack, lines: MutableList<Component>) {
        if (name(stack) != "Refuse Offer") return
        val container = visitorMenu(mc.gui.screen()) ?: return
        if (container.menu.slots[REFUSE_SLOT].item !== stack) return
        val reason = reason(container)
        if (!reason.blocked) return
        lines += Component.literal("")
        if (reason.rewards.isNotEmpty()) lines += Component.literal("§aRare visitor reward found: §9${reason.rewards.joinToString("§7, §9")}")
        if (reason.cheapBrass) {
            lines += Component.literal("§aCheap Brass: §6${dev.ice.features.PestProfitTracker.shortFormat(reason.perBrass ?: 0.0)} §acoins per Brass")
        }
        lines += Component.literal(if (bypassHeld()) "  §eUnlocked: release Shift and click" else "  §7(Press Shift to unlock for 3s)")
    }

    private fun draw(screen: Screen, g: GuiGraphicsExtractor) {
        val container = visitorMenu(screen) ?: return
        if (!blocked(container)) return
        val left = leftField?.getInt(container) ?: return
        val top = topField?.getInt(container) ?: return

        // Green outline around Accept Offer (SkyHanni "Outline")
        val accept = container.menu.slots[ACCEPT_SLOT]
        outline(g, left + accept.x, top + accept.y, 0xC855FF55.toInt())

        // Grey out Refuse Offer (not while unlocked)
        if (!bypassHeld()) {
            val refuse = container.menu.slots[REFUSE_SLOT]
            val x = left + refuse.x
            val y = top + refuse.y
            g.fill(x, y, x + 16, y + 16, 0xB4303030.toInt())
        }
    }

    private fun outline(g: GuiGraphicsExtractor, x: Int, y: Int, color: Int) {
        g.fill(x - 1, y - 1, x + 17, y, color)
        g.fill(x - 1, y + 16, x + 17, y + 17, color)
        g.fill(x - 1, y, x, y + 16, color)
        g.fill(x + 16, y, x + 17, y + 16, color)
    }

    private val leftField by lazy { field("leftPos") }
    private val topField by lazy { field("topPos") }

    private fun field(name: String) = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()

    private fun slotAt(container: AbstractContainerScreen<*>, mouseX: Double, mouseY: Double): Int? {
        val left = leftField?.getInt(container) ?: return null
        val top = topField?.getInt(container) ?: return null
        val slots = container.menu.slots
        for (i in slots.indices) {
            val x = left + slots[i].x
            val y = top + slots[i].y
            if (mouseX >= x && mouseX < x + 16 && mouseY >= y && mouseY < y + 16) return i
        }
        return null
    }
}
