package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.SoundEntry
import dev.ice.utils.Sounds
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/** Shared look for the sound screens: a panel with a title, a scrollable list and a row of footer buttons. */
abstract class SoundBaseScreen(title: String, protected val parent: Screen?) : Screen(Component.literal(title)) {
    protected class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    protected val hitboxes = mutableListOf<Hitbox>()
    protected var scroll = 0
    protected var maxScroll = 0
    protected var px = 0
    protected var py = 0
    protected var pw = 0
    protected var ph = 0

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        if (Theme.blur) runCatching { extractBlurredBackground(context) }
        context.fill(0, 0, width, height, Theme.BACKDROP)
    }

    protected fun inside(mx: Int, my: Int, x1: Int, y1: Int, x2: Int, y2: Int) = mx in x1 until x2 && my in y1 until y2

    protected fun panel(context: GuiGraphicsExtractor, heading: String, maxW: Int = 440, maxH: Int = 300) {
        pw = (width - 20).coerceAtMost(maxW)
        ph = (height - 20).coerceAtMost(maxH)
        px = (width - pw) / 2
        py = (height - ph) / 2
        Theme.panel(context, px, py, px + pw, py + ph)
        Theme.header(context, px, py, px + pw, py + 22)
        context.themed(mc.font, "§b❄ §f§l$heading", px + 8, py + 7, -1, true)
    }

    protected fun button(
        context: GuiGraphicsExtractor, text: String, x1: Int, y1: Int, x2: Int, y2: Int, mx: Int, my: Int,
        clip: IntRange? = null, onClick: () -> Unit,
    ) {
        val visible = clip == null || (y1 >= clip.first && y2 <= clip.last)
        val hover = inside(mx, my, x1, y1, x2, y2) && (clip == null || my in clip)
        context.fill(x1, y1, x2, y2, if (hover) Theme.CONTROL_HOVER else Theme.CONTROL)
        Theme.frame(context, x1, y1, x2, y2)
        val font = mc.font
        context.themed(font, text, (x1 + x2) / 2 - font.width(text) / 2, (y1 + y2) / 2 - 4, Theme.TEXT, false)
        if (visible) hitboxes += Hitbox(x1, y1, x2, y2, onClick)
    }

    /** Footer buttons spread over the panel width. */
    protected fun footer(context: GuiGraphicsExtractor, mx: Int, my: Int, vararg buttons: Pair<String, () -> Unit>) {
        val y = py + ph - 26
        val gap = 6
        val bw = (pw - 12 - gap * (buttons.size - 1)) / buttons.size
        buttons.forEachIndexed { i, (text, action) ->
            val x1 = px + 6 + i * (bw + gap)
            button(context, text, x1, y, x1 + bw, y + 18, mx, my, onClick = action)
        }
    }

    protected fun trim(text: String, maxWidth: Int): String {
        val font = mc.font
        if (font.width(text) <= maxWidth) return text
        var t = text
        while (t.isNotEmpty() && font.width("$t...") > maxWidth) t = t.dropLast(1)
        return "$t..."
    }

    protected fun radio(context: GuiGraphicsExtractor, x: Int, y: Int, on: Boolean) {
        context.fill(x, y, x + 10, y + 10, Theme.FIELD_BORDER)
        context.fill(x + 1, y + 1, x + 9, y + 9, Theme.CONTROL)
        if (on) context.fill(x + 3, y + 3, x + 7, y + 7, Theme.ACCENT)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()
        for (box in hitboxes.toList()) {
            if (inside(mx, my, box.x1, box.y1, box.x2, box.y2)) {
                box.onClick()
                return true
            }
        }
        return super.mouseClicked(event, doubled)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        scroll = (scroll - (verticalAmount * 20).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        Config.save()
        mc.gui.setScreen(parent)
    }
}

/**
 * Picks the sound of one alert: ICE default or one of the library sounds (one flag at a time).
 * [get] / [set] work with SoundEntry ids ("default" = ICE's).
 */
class SoundPickScreen(
    parent: Screen?,
    private val heading: String,
    private val get: () -> String,
    private val set: (String) -> Unit,
) : SoundBaseScreen("ICE - Sound", parent) {

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        panel(context, "Sound: $heading")
        val font = mc.font
        val top = py + 28
        val bottom = py + ph - 32
        val clip = top..bottom
        val ids = listOf(Sounds.DEFAULT_ID) + Config.data.sounds.library.map { it.id }
        val current = get().let { if (Sounds.entry(it) == null) Sounds.DEFAULT_ID else it }
        context.enableScissor(px + 4, top, px + pw - 4, bottom)
        var y = top - scroll
        for (id in ids) {
            val x1 = px + 6
            val x2 = px + pw - 6
            val hover = inside(mouseX, mouseY, x1, y, x2 - 26, y + 18) && mouseY in clip
            context.fill(x1, y, x2, y + 18, if (hover) Theme.CONTROL_HOVER else Theme.ROW)
            Theme.frame(context, x1, y, x2, y + 18)
            radio(context, x1 + 5, y + 4, id == current)
            val e = Sounds.entry(id)
            val desc = when {
                e == null -> "§7note block pling"
                e.type == "game" -> "§7game: ${e.gameId}"
                else -> "§7file: ${e.file}"
            }
            context.themed(font, "§f" + Sounds.nameOf(id), x1 + 20, y + 5, -1, false)
            context.themed(font, trim(desc, pw / 2 - 40), x1 + pw / 2 - 20, y + 5, -1, false)
            if (y >= top && y + 18 <= bottom) hitboxes += Hitbox(x1, y, x2 - 26, y + 18) { set(id); Config.save() }
            button(context, "§a▶", x2 - 22, y + 2, x2 - 4, y + 16, mouseX, mouseY, clip) { Sounds.play(id) }
            y += 20
        }
        context.disableScissor()
        maxScroll = (ids.size * 20 - (bottom - top)).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)
        footer(context, mouseX, mouseY, "Manage sounds" to { mc.gui.setScreen(SoundsScreen(this)) }, "Done" to { onClose() })
    }
}

/** /ice sound: the library of own (.ogg) and game sounds. */
class SoundsScreen(parent: Screen?) : SoundBaseScreen("ICE - Sounds", parent) {
    private var files: List<String> = emptyList()
    private var filesAt = 0L
    /** Sound dragged by its handle (≡) and where each row was drawn this frame. */
    private var dragged: SoundEntry? = null
    private val rows = java.util.IdentityHashMap<SoundEntry, Int>()

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        val entry = dragged ?: return super.mouseDragged(event, dx, dy)
        val my = event.y()
        val list = Config.data.sounds.library
        val target = rows.entries.firstOrNull { (e, ry) -> e !== entry && my >= ry && my < ry + 20 }?.key ?: return true
        val to = list.indexOf(target)
        if (to >= 0 && list.remove(entry)) list.add(to, entry)
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragged != null) {
            dragged = null
            Config.save()
            return true
        }
        return super.mouseReleased(event)
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        panel(context, "Sounds", maxH = 320)
        val font = mc.font
        context.themed(font, "§7Own sounds: put §f.ogg §7files into the sounds folder, then add them here.", px + 8, py + 28, -1, false)
        val top = py + 42
        val bottom = py + ph - 32
        val clip = top..bottom
        val library = Config.data.sounds.library
        if (System.currentTimeMillis() - filesAt > 1000) { files = Sounds.files(); filesAt = System.currentTimeMillis() }
        context.enableScissor(px + 4, top, px + pw - 4, bottom)
        var y = top - scroll
        if (library.isEmpty()) context.themed(font, "§8No sounds yet - only ICE's default is used.", px + 10, y + 4, -1, false)
        rows.clear()
        for (e in library.toList()) {
            val x1 = px + 6
            val x2 = px + pw - 6
            rows[e] = y
            val isDragged = dragged === e
            context.fill(x1, y, x2, y + 18, if (isDragged) Theme.CONTROL_HOVER else Theme.ROW)
            Theme.frame(context, x1, y, x2, y + 18)
            if (isDragged) context.fill(x1, y, x1 + 2, y + 18, Theme.ACCENT)
            // drag handle
            val handleHover = inside(mouseX, mouseY, x1 + 2, y, x1 + 14, y + 18) && mouseY in clip
            context.themed(font, if (isDragged || handleHover) "§b≡" else "§7≡", x1 + 5, y + 5, -1, false)
            if (y >= top && y + 18 <= bottom) hitboxes += Hitbox(x1 + 2, y, x1 + 14, y + 18) { dragged = e }
            val missing = e.type == "file" && e.file !in files
            val desc = if (e.type == "game") "§7game: ${e.gameId}" else (if (missing) "§cmissing: " else "§7file: ") + e.file
            context.themed(font, "§f" + trim(e.name.ifBlank { "Unnamed" }, pw / 3 - 12), x1 + 18, y + 5, -1, false)
            context.themed(font, trim(desc + " §8(${e.volume}% / ${"%.2f".format(java.util.Locale.ROOT, e.pitch / 100.0)})", pw / 2 - 70), x1 + pw / 3 + 14, y + 5, -1, false)
            button(context, "§c✕", x2 - 18, y + 2, x2 - 4, y + 16, mouseX, mouseY, clip) { Sounds.remove(e) }
            button(context, "Edit", x2 - 52, y + 2, x2 - 22, y + 16, mouseX, mouseY, clip) { mc.gui.setScreen(SoundEditScreen(this, e, e.type)) }
            button(context, "§a▶", x2 - 72, y + 2, x2 - 56, y + 16, mouseX, mouseY, clip) { Sounds.playEntry(e) }
            y += 20
        }
        context.disableScissor()
        maxScroll = (library.size * 20 - (bottom - top)).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)
        footer(
            context, mouseX, mouseY,
            "+ File sound" to { mc.gui.setScreen(SoundEditScreen(this, null, "file")) },
            "+ Game sound" to { mc.gui.setScreen(SoundEditScreen(this, null, "game")) },
            "Open folder" to { Sounds.openFolder() },
            "Done" to { onClose() },
        )
    }
}

/** Adds / changes one library sound: name, the .ogg file (one flag) or a game sound id, volume and pitch. */
class SoundEditScreen(parent: Screen?, private val original: SoundEntry?, private val type: String) : SoundBaseScreen("ICE - Sound", parent) {
    private var name = original?.name ?: ""
    private var file = original?.file ?: ""
    private var gameId = original?.gameId ?: ""
    private var volume = original?.volume ?: 100
    private var pitch = original?.pitch ?: 100
    private var files: List<String> = emptyList()
    private var filesAt = 0L
    private var dragging: Int = 0 // 1 = volume, 2 = pitch
    private var nameBox: EditBox? = null
    private var idBox: EditBox? = null
    private var sliderX1 = 0
    private var sliderX2 = 0

    override fun init() {
        nameBox = EditBox(mc.font, 0, 0, 100, 14, Component.literal("Name")).also { b ->
            b.setMaxLength(32)
            b.setHint(Component.literal("§8Name"))
            b.setValue(name)
            b.setResponder { name = it }
            addWidget(b)
        }
        idBox = if (type == "game") EditBox(mc.font, 0, 0, 100, 14, Component.literal("Sound id")).also { b ->
            b.setMaxLength(120)
            b.setHint(Component.literal("§8e.g. entity.experience_orb.pickup"))
            b.setValue(gameId)
            b.setResponder { gameId = it.trim() }
            addWidget(b)
        } else null
    }

    private fun current() = SoundEntry().also {
        it.id = original?.id ?: ""
        it.name = name
        it.type = type
        it.file = file
        it.gameId = gameId
        it.volume = volume
        it.pitch = pitch
    }

    private fun save() {
        if (type == "file" && file.isBlank()) return
        if (type == "game" && gameId.isBlank()) return
        val target = original ?: SoundEntry().also { it.id = Sounds.newId(); Config.data.sounds.library.add(it) }
        target.name = name.ifBlank { if (type == "file") file.removeSuffix(".ogg") else gameId.substringAfterLast('.') }
        target.type = type
        target.file = file
        target.gameId = gameId
        target.volume = volume
        target.pitch = pitch
        Config.save()
        onClose()
    }

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        hitboxes.clear()
        panel(context, if (original == null) (if (type == "file") "Add file sound" else "Add game sound") else "Edit sound", maxH = 320)
        val font = mc.font
        val x1 = px + 8
        val x2 = px + pw - 8
        var y = py + 30

        context.themed(font, "§7Name", x1, y + 3, -1, false)
        nameBox?.let { b -> b.setX(x1 + 60); b.setY(y); b.setWidth(x2 - x1 - 60); b.extractRenderState(context, mouseX, mouseY, delta) }
        y += 20

        if (type == "game") {
            context.themed(font, "§7Sound id", x1, y + 3, -1, false)
            idBox?.let { b -> b.setX(x1 + 60); b.setY(y); b.setWidth(x2 - x1 - 60); b.extractRenderState(context, mouseX, mouseY, delta) }
            y += 18
            val known = gameId.isNotBlank() && Sounds.gameSoundExists(gameId)
            context.themed(font, if (gameId.isBlank()) "§8Any Minecraft sound, as in /playsound" else if (known) "§a✔ Known sound" else "§c✖ Unknown sound id", x1 + 60, y, -1, false)
            y += 14
        } else {
            if (System.currentTimeMillis() - filesAt > 1000) { files = Sounds.files(); filesAt = System.currentTimeMillis() }
            context.themed(font, "§7File §8(.ogg in the sounds folder)", x1, y, -1, false)
            y += 12
            val top = y
            val bottom = py + ph - 100
            val clip = top..bottom
            context.enableScissor(x1, top, x2, bottom)
            var ry = top - scroll
            if (files.isEmpty()) context.themed(font, "§8No .ogg files yet - use \"Open folder\".", x1 + 4, ry + 4, -1, false)
            for (f in files) {
                val hover = inside(mouseX, mouseY, x1, ry, x2, ry + 16) && mouseY in clip
                context.fill(x1, ry, x2, ry + 16, if (hover) Theme.CONTROL_HOVER else Theme.ROW)
                radio(context, x1 + 4, ry + 3, f == file)
                context.themed(font, "§f" + trim(f, x2 - x1 - 24), x1 + 18, ry + 4, -1, false)
                if (ry >= top && ry + 16 <= bottom) hitboxes += Hitbox(x1, ry, x2, ry + 16) { file = f }
                ry += 17
            }
            context.disableScissor()
            maxScroll = (files.size * 17 - (bottom - top)).coerceAtLeast(0)
            scroll = scroll.coerceIn(0, maxScroll)
            y = bottom + 4
            button(context, "Open folder", x1, y, x1 + 90, y + 16, mouseX, mouseY) { Sounds.openFolder() }
            y += 20
        }

        sliderX1 = x1 + 60
        sliderX2 = x2 - 50
        slider(context, "Volume", y, volume, 0, 200, "$volume%") { dragging = 1; setFromMouse(mouseX) }
        y += 18
        slider(context, "Pitch", y, pitch, 50, 200, "%.2f".format(java.util.Locale.ROOT, pitch / 100.0)) { dragging = 2; setFromMouse(mouseX) }

        footer(
            context, mouseX, mouseY,
            "§a▶ Test" to { Sounds.playEntry(current()) },
            "Save" to { save() },
            "Cancel" to { onClose() },
        )
    }

    private fun slider(context: GuiGraphicsExtractor, label: String, y: Int, value: Int, min: Int, max: Int, text: String, onPress: () -> Unit) {
        val font = mc.font
        context.themed(font, "§7$label", px + 8, y + 3, -1, false)
        val t = (value - min).toFloat() / (max - min)
        context.fill(sliderX1, y + 6, sliderX2, y + 9, Theme.CONTROL)
        context.fill(sliderX1, y + 6, sliderX1 + ((sliderX2 - sliderX1) * t).toInt(), y + 9, Theme.ACCENT_DIM)
        val hx = sliderX1 + ((sliderX2 - sliderX1) * t).toInt()
        context.fill(hx - 2, y + 2, hx + 3, y + 13, Theme.ACCENT)
        context.themed(font, "§f$text", sliderX2 + 8, y + 3, -1, false)
        hitboxes += Hitbox(sliderX1 - 3, y, sliderX2 + 4, y + 15, onPress)
    }

    private fun setFromMouse(mx: Int) {
        val t = ((mx - sliderX1).toFloat() / (sliderX2 - sliderX1)).coerceIn(0f, 1f)
        when (dragging) {
            1 -> volume = (t * 200).toInt() / 5 * 5
            2 -> pitch = (50 + t * 150).toInt() / 5 * 5
        }
    }

    override fun mouseDragged(event: MouseButtonEvent, dx: Double, dy: Double): Boolean {
        if (dragging != 0) {
            setFromMouse(event.x().toInt())
            return true
        }
        return super.mouseDragged(event, dx, dy)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        dragging = 0
        return super.mouseReleased(event)
    }
}
