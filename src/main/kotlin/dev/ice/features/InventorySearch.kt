package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.gui.Theme
import dev.ice.utils.Calculator
import dev.ice.utils.Chat
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.components.events.GuiEventListener
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.client.input.KeyEvent
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.inventory.Slot
import net.minecraft.world.item.ItemStack
import java.lang.reflect.Method
import java.util.Collections
import java.util.WeakHashMap

/**
 * Inventory -> Inventory Search: Ctrl+F in any menu opens a field under it; items whose name (or lore) contains
 * the text are highlighted. Math typed there is calculated ("2.5m/64" -> "= 39,063"). "Keep the field open" keeps
 * it after Enter and in the next menus.
 */
object InventorySearch {
    private val config get() = Config.inventory.inventorySearch
    private const val WIDTH = 200
    private const val HEIGHT = 20
    private const val KEY_F = 9

    private var query = ""
    private var result: Double? = null
    private var box: EditBox? = null
    private var open = false
    private val hooked: MutableSet<Screen> = Collections.newSetFromMap(WeakHashMap())

    private val addWidgetMethods: List<Method> by lazy {
        listOf("addRenderableWidget", "addWidget", "addRenderableOnly").mapNotNull { name ->
            runCatching { Screen::class.java.getDeclaredMethod(name, GuiEventListener::class.java).apply { isAccessible = true } }.getOrNull()
        }
    }

    fun register() {
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen is AbstractContainerScreen<*>) attach(screen)
        }
    }

    private fun attach(screen: AbstractContainerScreen<*>) {
        val edit = EditBox(mc.font, 0, 0, WIDTH - 12, 8, Component.literal("Search"))
        edit.setMaxLength(64)
        edit.setBordered(false)
        edit.setTextColor(-1)
        edit.value = query
        edit.setResponder { text ->
            query = text
            result = Calculator.evaluate(text)
        }
        open = config.pinned
        edit.visible = open
        box = if (addWidget(screen, edit)) edit else null
        layout(screen, edit)
        if (!hooked.add(screen)) return
        ScreenEvents.afterBackground(screen).register { s, g, _, _, _ -> runCatching { drawPanel(s, g) } }
        ScreenEvents.afterExtract(screen).register { s, g, _, _, _ -> runCatching { drawOverlay(s, g) } }
        ScreenKeyboardEvents.allowKeyPress(screen).register { s, event -> onKey(s, event) }
        ScreenMouseEvents.allowMouseClick(screen).register { s, event -> onMouse(s, event.x(), event.y()) }
        ScreenEvents.remove(screen).register { box = null }
    }

    private fun addWidget(screen: Screen, widget: EditBox): Boolean =
        addWidgetMethods.any { method -> runCatching { method.invoke(screen, widget) != null }.getOrDefault(false) }

    private fun panelLeft(screen: Screen) = screen.width / 2 - WIDTH / 2
    private fun panelTop(screen: Screen) = screen.height - 30 - HEIGHT

    private fun layout(screen: Screen, edit: EditBox) {
        edit.x = panelLeft(screen) + 6
        edit.y = panelTop(screen) + 6
        edit.width = WIDTH - 12
        edit.height = 8
    }

    private fun inside(screen: Screen, x: Double, y: Double): Boolean {
        val left = panelLeft(screen)
        val top = panelTop(screen)
        return x >= left && x < left + WIDTH && y >= top && y < top + HEIGHT
    }

    private fun visible() = config.enabled && (open || config.pinned || query.isNotBlank())

    /** false = the key is used here. */
    private fun onKey(screen: Screen, event: KeyEvent): Boolean {
        if (!config.enabled) return true
        val edit = box
        if (event.key() == KEY_F && event.hasControlDown()) {
            if (edit == null) {
                Chat.error("Inventory Search: the text field could not be added to this screen.")
                return true
            }
            if (open) {
                config.pinned = false
                close(screen, true)
            } else {
                config.pinned = true
                open = true
                edit.visible = true
                screen.focused = edit
                edit.value = query
            }
            Config.save()
            return false
        }
        if (!open || edit == null) return true
        if (event.isEscape) {
            if (typing(screen) && query.isNotEmpty()) {
                unfocus(screen, true)
                return false
            }
            return true
        }
        if (event.isConfirmation) {
            if (config.pinned) unfocus(screen, false) else close(screen, false)
            return false
        }
        if (typing(screen)) {
            edit.keyPressed(event)
            return false
        }
        return true
    }

    private fun onMouse(screen: Screen, x: Double, y: Double): Boolean {
        if (!config.enabled || !open) return true
        val edit = box ?: return true
        if (inside(screen, x, y)) {
            screen.focused = edit
            return false
        }
        if (config.pinned) {
            screen.focused = null
            return true
        }
        close(screen, false)
        return true
    }

    private fun close(screen: Screen, clear: Boolean) {
        open = false
        box?.visible = false
        screen.focused = null
        if (clear) clearQuery()
    }

    private fun unfocus(screen: Screen, clear: Boolean) {
        screen.focused = null
        if (clear) clearQuery()
    }

    private fun clearQuery() {
        query = ""
        result = null
        box?.value = ""
    }

    private fun typing(screen: Screen): Boolean {
        val edit = box ?: return false
        return (screen as? AbstractContainerScreen<*>)?.focused === edit
    }

    private fun drawPanel(screen: Screen, g: GuiGraphicsExtractor) {
        if (!visible()) return
        val left = panelLeft(screen)
        val top = panelTop(screen)
        g.fill(left, top, left + WIDTH, top + HEIGHT, 0xC80F0F0F.toInt())
        g.fill(left, top + HEIGHT - 1, left + WIDTH, top + HEIGHT, if (open) Theme.ACCENT else 0x30FFFFFF)
    }

    private fun drawOverlay(screen: Screen, g: GuiGraphicsExtractor) {
        if (!visible()) return
        val font = mc.font
        val left = panelLeft(screen)
        val top = panelTop(screen)
        val right = left + WIDTH - 6
        val textY = top + 6
        val value = result
        if (value != null) {
            val text = "§e= " + Calculator.format(value)
            g.text(font, text, right - font.width(text), textY, -1, true)
        } else if (query.isEmpty()) {
            g.text(font, "§8Search...", left + 6, textY, -1, true)
        }
        if (!open && query.isNotEmpty()) g.text(font, query, left + 6, textY, -1, true)
    }

    /** From MixinAbstractContainerScreen, for every slot drawn. */
    fun drawSlot(g: GuiGraphicsExtractor, slot: Slot) {
        if (!matches(slot.item)) return
        var color = config.highlightColor.current()
        if (color ushr 24 == 0) color = color or 0x66000000
        g.fill(slot.x, slot.y, slot.x + 16, slot.y + 16, color)
    }

    private fun matches(stack: ItemStack): Boolean {
        if (!config.enabled || query.isBlank() || stack.isEmpty) return false
        val ignoreCaps = config.ignoreCaps
        if (SkyBlockData.stripColor(stack.hoverName.string).contains(query, ignoreCaps)) return true
        if (!config.searchLore) return false
        val lore = stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string) }.orEmpty()
        return lore.any { it.contains(query, ignoreCaps) }
    }
}
