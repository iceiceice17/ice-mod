package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.utils.now
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.world.inventory.Slot
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap

/**
 * Inventory -> Highlight Active Pet: the summoned pet in the Pets menu (lore "Click to despawn" / "This pet is
 * active", or the current pet slot of the Pets menu) gets a colored background.
 */
object ActivePetHighlight {
    private val config get() = Config.inventory.activePet
    private val markers = listOf("click to despawn", "this pet is active")
    private const val CURRENT_PET_SLOT = 4
    private val petName = Regex("^\\[Lvl [\\d,]+]")
    private val pages = Regex("^\\(\\s*\\d+\\s*/\\s*\\d+\\s*\\)\\s*")

    private var cachedScreen: Screen? = null
    private var cachedAt = 0L
    private var cachedSlot = -1
    @Volatile private var lastDrawAt = 0L

    private val leftField: Field? by lazy { field("leftPos") }
    private val topField: Field? by lazy { field("topPos") }

    fun isActivePetLore(lines: List<String>) = lines.any { line -> markers.any { line.contains(it, ignoreCase = true) } }

    private fun isPetsMenuTitle(title: String) =
        SkyBlockData.stripColor(title).trim().replace(pages, "").startsWith("Pets", ignoreCase = true)

    private fun activeSlot(screen: AbstractContainerScreen<*>): Int {
        if (cachedScreen === screen && now() - cachedAt < 250) return cachedSlot
        var found = screen.menu.slots.indexOfFirst { isActivePet(it) }
        if (found < 0 && isPetsMenuTitle(screen.title.string)) {
            val slot = screen.menu.slots.getOrNull(CURRENT_PET_SLOT)
            if (slot != null && looksLikePet(slot)) found = CURRENT_PET_SLOT
        }
        cachedScreen = screen
        cachedAt = now()
        cachedSlot = found
        return found
    }

    private fun isActivePet(slot: Slot): Boolean {
        val stack = slot.item
        if (stack.isEmpty) return false
        val lore = runCatching { stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() } }.getOrNull() ?: return false
        return isActivePetLore(lore)
    }

    private fun looksLikePet(slot: Slot): Boolean {
        val stack = slot.item
        if (stack.isEmpty) return false
        return petName.containsMatchIn(SkyBlockData.stripColor(stack.hoverName.string).trim())
    }

    /** From MixinAbstractContainerScreen, for every slot drawn. */
    fun drawOverlay(g: GuiGraphicsExtractor, slot: Slot) {
        if (!config.enabled) return
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return
        val index = activeSlot(screen)
        if (index < 0 || screen.menu.slots.getOrNull(index) !== slot) return
        paint(g, slot.x, slot.y)
        lastDrawAt = now()
    }

    private fun paint(g: GuiGraphicsExtractor, x: Int, y: Int) {
        val argb = config.color.current()
        val alpha = ((argb ushr 24) and 0xFF).coerceAtLeast(64)
        g.fill(x, y, x + 16, y + 16, (alpha shl 24) or (argb and 0xFFFFFF))
    }

    /** Fallback for screens whose slots aren't drawn through the mixin (other mods' menus). */
    fun register() {
        val hooked: MutableSet<Screen> = Collections.newSetFromMap(WeakHashMap())
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            ScreenEvents.afterBackground(screen).register { s, g, _, _, _ -> runCatching { drawFallback(s, g) } }
        }
    }

    private fun drawFallback(screen: Screen, g: GuiGraphicsExtractor) {
        if (!config.enabled) return
        val container = screen as? AbstractContainerScreen<*> ?: return
        if (now() - lastDrawAt < 40) return
        val index = activeSlot(container)
        if (index < 0) return
        val slot = container.menu.slots.getOrNull(index) ?: return
        val left = leftField?.getInt(container) ?: return
        val top = topField?.getInt(container) ?: return
        paint(g, left + slot.x, top + slot.y)
    }

    private fun field(name: String): Field? = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()
}
