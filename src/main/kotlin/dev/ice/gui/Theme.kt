package dev.ice.gui

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component

/**
 * ICE GUI styles (Misc -> GUI -> Style): Default (ice: deep navy, ice blue, frost white), Dark, Light, Pink,
 * Transparent (see-through panels on a blurred game, black frames between options).
 * The dimming of the game around the windows ([BACKDROP]) is the same in every style.
 */
object Theme {
    class Palette(
        val panel: Int,
        val header: Int,
        val headerTop: Int,
        val sidebar: Int,
        val accent: Int,
        val accentDim: Int,
        val row: Int,
        val rowHover: Int,
        val control: Int,
        val controlHover: Int,
        val section: Int,
        val sectionHover: Int,
        val switchOn: Int,
        val switchOff: Int,
        val knob: Int,
        val text: Int,
        val textDim: Int,
        val fieldBorder: Int,
        val border: Int,
        /** Drop shadows and text shadows. */
        val shadows: Boolean = true,
        /** Black frames around rows, section headers and switches. */
        val outlines: Boolean = false,
        /** Blur the game behind the windows. */
        val blur: Boolean = false,
        /** §-colors swapped in texts (light backgrounds need dark text). */
        val recolor: Map<Char, Char> = emptyMap(),
    )

    enum class Style(val displayName: String, val palette: Palette) {
        DEFAULT(
            "Default",
            Palette(
                panel = 0xF20A1828.toInt(), header = 0xFF0F2742.toInt(), headerTop = 0xFF173A5E.toInt(), sidebar = 0xFF0C1F35.toInt(),
                accent = 0xFF7FDBFF.toInt(), accentDim = 0xFF3E8FC0.toInt(),
                row = 0xFF10243B.toInt(), rowHover = 0xFF163150.toInt(), control = 0xFF1B3B5E.toInt(), controlHover = 0xFF275482.toInt(),
                section = 0xFF132C49.toInt(), sectionHover = 0xFF1A3A5F.toInt(),
                switchOn = 0xFF5BC8F5.toInt(), switchOff = 0xFF2A3B52.toInt(), knob = 0xFFF5FBFF.toInt(),
                text = 0xFFE6F4FF.toInt(), textDim = 0xFF9CC3E6.toInt(), fieldBorder = 0xFF3E6E9C.toInt(), border = 0x5A7FDBFF,
            ),
        ),
        DARK(
            "Dark",
            Palette(
                panel = 0xF50C0C0F.toInt(), header = 0xFF141418.toInt(), headerTop = 0xFF202026.toInt(), sidebar = 0xFF101013.toInt(),
                accent = 0xFF7FDBFF.toInt(), accentDim = 0xFF3E7FA8.toInt(),
                row = 0xFF18181D.toInt(), rowHover = 0xFF232329.toInt(), control = 0xFF26262E.toInt(), controlHover = 0xFF34343E.toInt(),
                section = 0xFF1B1B21.toInt(), sectionHover = 0xFF26262D.toInt(),
                switchOn = 0xFF5BC8F5.toInt(), switchOff = 0xFF35353D.toInt(), knob = 0xFFF0F0F0.toInt(),
                text = 0xFFEDEDED.toInt(), textDim = 0xFFA2A2AA.toInt(), fieldBorder = 0xFF4A4A55.toInt(), border = 0x40FFFFFF,
            ),
        ),
        LIGHT(
            "Light",
            Palette(
                panel = 0xF5F3F6F9.toInt(), header = 0xFFDCE5EE.toInt(), headerTop = 0xFFEDF2F7.toInt(), sidebar = 0xFFE4EAF1.toInt(),
                accent = 0xFF2C8FD6.toInt(), accentDim = 0xFF7FB2DA.toInt(),
                row = 0xFFE8EDF3.toInt(), rowHover = 0xFFDAE3EC.toInt(), control = 0xFFD2DCE7.toInt(), controlHover = 0xFFC2D1E0.toInt(),
                section = 0xFFDEE6EF.toInt(), sectionHover = 0xFFD0DCE8.toInt(),
                switchOn = 0xFF2C8FD6.toInt(), switchOff = 0xFFB5C2CF.toInt(), knob = 0xFFFFFFFF.toInt(),
                text = 0xFF1B2632.toInt(), textDim = 0xFF566779.toInt(), fieldBorder = 0xFF8CA4BB.toInt(), border = 0x602C8FD6,
                shadows = false,
                recolor = mapOf('f' to '0', '7' to '8', 'b' to '3', 'e' to '6', 'a' to '2', 'c' to '4', 'd' to '5'),
            ),
        ),
        PINK(
            "Pink",
            Palette(
                panel = 0xF2361A2D.toInt(), header = 0xFF4A1F40.toInt(), headerTop = 0xFF602A53.toInt(), sidebar = 0xFF3E1B35.toInt(),
                accent = 0xFFFF8FD0.toInt(), accentDim = 0xFFC0609C.toInt(),
                row = 0xFF44203B.toInt(), rowHover = 0xFF552849.toInt(), control = 0xFF5A2A4E.toInt(), controlHover = 0xFF713663.toInt(),
                section = 0xFF4B2342.toInt(), sectionHover = 0xFF5D2C52.toInt(),
                switchOn = 0xFFFF8FD0.toInt(), switchOff = 0xFF4E2C47.toInt(), knob = 0xFFFFF5FB.toInt(),
                text = 0xFFFFEDF7.toInt(), textDim = 0xFFE3A9CA.toInt(), fieldBorder = 0xFFA05A8A.toInt(), border = 0x5AFF8FD0,
                recolor = mapOf('b' to 'd', '3' to '5'),
            ),
        ),
        TRANSPARENT(
            "Transparent",
            Palette(
                panel = 0x38000000, header = 0x60000000, headerTop = 0x70101010, sidebar = 0x30000000,
                accent = 0xFF7FDBFF.toInt(), accentDim = 0xFF3E8FC0.toInt(),
                row = 0x40000000, rowHover = 0x60000000, control = 0x60181818, controlHover = 0x80282828.toInt(),
                section = 0x50000000, sectionHover = 0x70000000,
                switchOn = 0xFF5BC8F5.toInt(), switchOff = 0x80303030.toInt(), knob = 0xFFF5F5F5.toInt(),
                text = 0xFFFFFFFF.toInt(), textDim = 0xFFD0D0D0.toInt(), fieldBorder = 0xFF000000.toInt(), border = 0xFF000000.toInt(),
                shadows = false, outlines = true, blur = true,
            ),
        ),
    }

    val style: Style
        get() = runCatching { Style.valueOf(dev.ice.config.Config.ui.style) }.getOrDefault(Style.DEFAULT)

    private val p get() = style.palette

    /** Dimming of the game around the windows: the same in every style. */
    const val BACKDROP = 0xA0050E1C.toInt()

    val PANEL get() = p.panel
    val HEADER get() = p.header
    val HEADER_TOP get() = p.headerTop
    val SIDEBAR get() = p.sidebar

    /** Accent (lines, selected tab marker, scrollbar). */
    val ACCENT get() = p.accent
    val ACCENT_DIM get() = p.accentDim

    val ROW get() = p.row
    val ROW_HOVER get() = p.rowHover
    val CONTROL get() = p.control
    val CONTROL_HOVER get() = p.controlHover
    val SECTION get() = p.section
    val SECTION_HOVER get() = p.sectionHover

    val SWITCH_ON get() = p.switchOn
    val SWITCH_OFF get() = p.switchOff
    val KNOB get() = p.knob

    val TEXT get() = p.text
    val TEXT_DIM get() = p.textDim
    val FIELD_BORDER get() = p.fieldBorder
    val BORDER get() = p.border

    val blur get() = p.blur
    val outlines get() = p.outlines
    val shadowsOn get() = p.shadows

    // ---------------- Drawing helpers ----------------

    /** Soft drop shadow under a box: a few translucent layers, a little lower than the box. */
    fun shadow(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, size: Int = 7) {
        if (!p.shadows) return
        for (i in size downTo 1) {
            g.fill(x1 - i, y1 - i + 3, x2 + i, y2 + i + 3, 0x16000000)
        }
    }

    /** Small shadow under a control (buttons, switches, selected tab, section headers). */
    fun smallShadow(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int) {
        if (outlines) {
            g.outline(x1 - 1, y1 - 1, x2 - x1 + 2, y2 - y1 + 2, 0xFF000000.toInt())
            return
        }
        if (!p.shadows) return
        g.fill(x1 + 1, y2, x2 + 1, y2 + 2, 0x60000000)
        g.fill(x2, y1 + 2, x2 + 2, y2, 0x40000000)
    }

    /** Frame around a row / switch in the Transparent style. */
    fun frame(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int) {
        if (outlines) g.outline(x1 - 1, y1 - 1, x2 - x1 + 2, y2 - y1 + 2, 0xFF000000.toInt())
    }

    /** Shadow of a switch knob. */
    fun knobShadow(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int) {
        if (p.shadows) g.fill(x1 + 1, y1 + 1, x2 + 1, y2 + 1, 0x60000000)
    }

    /** How far each of the first [r] rows of a rounded corner is pulled in. */
    private val insetCache = HashMap<Int, IntArray>()

    private fun insets(r: Int): IntArray = insetCache.getOrPut(r) {
        IntArray(r) { i ->
            val dy = r - i - 0.5
            Math.round(r - Math.sqrt((r * r - dy * dy).coerceAtLeast(0.0))).toInt()
        }
    }

    /** A rectangle with rounded corners of radius [r] ([top] / [bottom] = which corners are round). */
    fun roundFill(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, color: Int, r: Int, top: Boolean = true, bottom: Boolean = true) =
        roundCorners(g, x1, y1, x2, y2, color, r, top, top, bottom, bottom)

    /** A rectangle where only the chosen corners (top-left, top-right, bottom-left, bottom-right) are round. */
    fun roundCorners(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, color: Int, r: Int, tl: Boolean, tr: Boolean, bl: Boolean, br: Boolean) {
        val h = y2 - y1
        val rr = r.coerceAtMost(minOf(h, x2 - x1) / 2).coerceAtLeast(0)
        if (rr == 0 || !(tl || tr || bl || br)) {
            g.fill(x1, y1, x2, y2, color)
            return
        }
        val ins = insets(rr)
        val topRows = if (tl || tr) rr else 0
        val bottomRows = if (bl || br) rr else 0
        for (i in 0 until topRows) g.fill(x1 + if (tl) ins[i] else 0, y1 + i, x2 - if (tr) ins[i] else 0, y1 + i + 1, color)
        if (h - topRows - bottomRows > 0) g.fill(x1, y1 + topRows, x2, y2 - bottomRows, color)
        for (i in 0 until bottomRows) g.fill(x1 + if (bl) ins[i] else 0, y2 - i - 1, x2 - if (br) ins[i] else 0, y2 - i, color)
    }

    /** A 1 px rounded frame (only the ring: what is inside stays see-through). */
    fun roundOutline(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, color: Int, r: Int) {
        val rr = r.coerceAtMost(minOf(y2 - y1, x2 - x1) / 2).coerceAtLeast(0)
        if (rr == 0) {
            g.outline(x1, y1, x2 - x1, y2 - y1, color)
            return
        }
        val ins = insets(rr)
        // Straight edges
        g.fill(x1 + rr, y1, x2 - rr, y1 + 1, color)
        g.fill(x1 + rr, y2 - 1, x2 - rr, y2, color)
        g.fill(x1, y1 + rr, x1 + 1, y2 - rr, color)
        g.fill(x2 - 1, y1 + rr, x2, y2 - rr, color)
        // Corners: per row, from this row's edge to the previous row's edge
        for (i in 0 until rr) {
            val a = ins[i]
            val b = if (i == 0) rr else ins[i - 1]
            val w = (b - a).coerceAtLeast(1)
            g.fill(x1 + a, y1 + i, x1 + a + w, y1 + i + 1, color)
            g.fill(x2 - a - w, y1 + i, x2 - a, y1 + i + 1, color)
            g.fill(x1 + a, y2 - i - 1, x1 + a + w, y2 - i, color)
            g.fill(x2 - a - w, y2 - i - 1, x2 - a, y2 - i, color)
        }
    }

    /** Rounded vertical gradient (header). */
    private fun roundGradient(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, from: Int, to: Int, r: Int) {
        val ins = insets(r)
        val h = (y2 - y1).coerceAtLeast(1)
        for (i in 0 until r) g.fill(x1 + ins[i], y1 + i, x2 - ins[i], y1 + i + 1, Anim.blend(from, to, i.toFloat() / h))
        g.fillGradient(x1, y1 + r, x2, y2, Anim.blend(from, to, r.toFloat() / h), to)
    }

    const val RADIUS = 5

    /** A window: shadow, rounded panel, thin rounded frame. */
    fun panel(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int) {
        shadow(g, x1, y1, x2, y2)
        // Frame as a ring only: a see-through style (Translucent) must not get the frame color behind the panel
        roundFill(g, x1, y1, x2, y2, PANEL, RADIUS)
        roundOutline(g, x1 - 1, y1 - 1, x2 + 1, y2 + 1, BORDER, RADIUS + 1)
    }

    /** Window header: rounded gradient, accent line and a soft shadow under it. */
    fun header(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int) {
        roundGradient(g, x1, y1, x2, y2, HEADER_TOP, HEADER, RADIUS)
        g.fill(x1, y2 - 1, x2, y2, ACCENT)
        if (p.shadows) g.fillGradient(x1, y2, x2, y2 + 5, 0x60000000, 0x00000000)
    }

    // ---------------- Text ----------------

    private val recolorCache = HashMap<String, String>()

    /** §-colors of the current style (light backgrounds: white / light gray / aqua... -> dark ones). */
    fun recolor(text: String): String {
        val map = p.recolor
        if (map.isEmpty() || text.indexOf('§') < 0) return text
        if (recolorCache.size > 2048) recolorCache.clear()
        return recolorCache.getOrPut("${style.ordinal}|$text") {
            val sb = StringBuilder(text)
            var i = 0
            while (i < sb.length - 1) {
                if (sb[i] == '§') map[sb[i + 1].lowercaseChar()]?.let { sb.setCharAt(i + 1, it) }
                i++
            }
            sb.toString()
        }
    }

    /** White (-1) text color -> the style's text color. */
    fun color(color: Int): Int = if (color == -1 || color == 0xFFFFFFFF.toInt()) TEXT else color

    /** Text shadows everywhere except on the light background. */
    fun shadowText(shadow: Boolean) = shadow && style != Style.LIGHT
}

/**
 * Small GUI animations (all time based, so they're smooth at any FPS): ease-out curves, switches whose knob
 * slides and color fades, windows that slide up a few pixels and fade in when opened.
 */
object Anim {
    fun easeOut(t: Float): Float {
        val c = 1f - t.coerceIn(0f, 1f)
        return 1f - c * c * c
    }

    private class State(var value: Float, var time: Long)

    private val states = HashMap<String, State>()

    /** Value of [key] moving to [target] (0..1) in [durationMs]; the first call starts at the target. */
    fun value(key: String, target: Float, durationMs: Float): Float {
        val now = System.nanoTime()
        val st = states.getOrPut(key) { State(target, now) }
        val step = ((now - st.time) / 1_000_000f / durationMs).coerceIn(0f, 1f)
        st.time = now
        st.value = if (st.value < target) minOf(target, st.value + step) else maxOf(target, st.value - step)
        if (states.size > 4096) states.clear()
        return st.value
    }

    fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(shift: Int) = (((a ushr shift) and 0xFF) + (((b ushr shift) and 0xFF) - ((a ushr shift) and 0xFF)) * t).toInt().coerceIn(0, 255)
        return (ch(24) shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** A 26 x 10 switch at ([x1], [y1]); [key] keeps its animation between frames. */
    fun switch(g: GuiGraphicsExtractor, x1: Int, y1: Int, on: Boolean, key: String) {
        val x2 = x1 + 26
        val t = easeOut(value("switch/$key", if (on) 1f else 0f, 160f))
        // Smooth (anti-aliased) pill + round knob
        if (Theme.outlines) SmoothTextures.pill(g, x1 - 1, y1 - 1, 28, 12, 0xFF000000.toInt())
        SmoothTextures.pill(g, x1, y1, 26, 10, blend(Theme.SWITCH_OFF, Theme.SWITCH_ON, t))
        // The knob moves by fractions of a pixel (no steps)
        val pose = g.pose()
        pose.pushMatrix()
        pose.translate(x1 + 1 + 16f * t, y1 + 1f)
        if (Theme.shadowsOn) SmoothTextures.circle(g, 0, 1, 8, 0x50000000)
        SmoothTextures.circle(g, 0, 0, 8, Theme.KNOB)
        pose.popMatrix()
    }

    /** Window opening: slides up 8 px and fades in (200 ms), starting at its first frame. */
    class Open {
        private var start = 0L

        private fun t(): Float {
            val now = System.nanoTime()
            if (start == 0L) start = now
            return easeOut((now - start) / 1_000_000f / 200f)
        }

        val done get() = start != 0L && t() >= 1f

        fun begin(g: GuiGraphicsExtractor) {
            g.pose().pushMatrix()
            g.pose().translate(0f, (1f - t()) * 8f)
        }

        /** Ends the slide; the window ([x1]..[y2]) is covered by its own color fading out. */
        fun end(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int) {
            val alpha = ((1f - t()) * ((Theme.PANEL ushr 24) and 0xFF)).toInt()
            if (alpha > 0) Theme.roundFill(g, x1 - 1, y1 - 1, x2 + 1, y2 + 1, (Theme.PANEL and 0x00FFFFFF) or (alpha shl 24), Theme.RADIUS + 1)
            g.pose().popMatrix()
        }
    }
}

/** Text in the current style's colors (used for all text of the ICE windows). */
fun GuiGraphicsExtractor.themed(font: Font, text: String, x: Int, y: Int, color: Int, shadow: Boolean) =
    text(font, Theme.recolor(text), x, y, Theme.color(color), Theme.shadowText(shadow))

fun GuiGraphicsExtractor.themed(font: Font, text: Component, x: Int, y: Int, color: Int, shadow: Boolean) =
    text(font, text, x, y, Theme.color(color), Theme.shadowText(shadow))
