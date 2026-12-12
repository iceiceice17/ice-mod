package dev.ice.render

import dev.ice.Ice.mc
import dev.ice.config.Position
import dev.ice.features.Features
import dev.ice.features.HudLine
import dev.ice.gui.PositionEditorScreen
import dev.ice.utils.now
import net.minecraft.client.gui.GuiGraphicsExtractor

/** Упрощённая замена Renderable / Position.renderRenderables из SkyHanni. */
object HudRenderer {
    private const val TEXT_LINE_HEIGHT = 10
    private const val ICON_LINE_HEIGHT = 18
    private const val ICON_SIZE = 18

    private const val REBUILD_MS = 100L
    private var lastBuild = 0L

    /** Lines of one HUD element with their size, measured once per rebuild (not every frame). */
    private class Built(val lines: List<HudLine>, val size: Pair<Int, Int>)

    private val cache = HashMap<dev.ice.features.HudFeature, Built>()
    private val empty = Built(emptyList(), 0 to 0)

    fun renderAll(context: GuiGraphicsExtractor) {
        if (mc.gui.hud.isHidden) return
        // Редактор рисует элементы сам
        if (mc.gui.screen() !is PositionEditorScreen) {
            // Lines are rebuilt 10 times a second, not every frame (at 240 FPS that is 24x less work);
            // their width (font measuring) is computed then too, so a frame only draws
            val time = now()
            val refresh = time - lastBuild >= REBUILD_MS
            if (refresh) lastBuild = time
            val perf = dev.ice.utils.Perf
            for (feature in Features.all) {
                val built = if (refresh || feature !in cache) {
                    val lines = try {
                        if (perf.running) perf.measure("HUD lines: " + feature.label) { feature.lines() } else feature.lines()
                    } catch (e: Exception) {
                        emptyList()
                    }
                    (if (lines.isEmpty()) empty else Built(lines, size(lines))).also { cache[feature] = it }
                } else {
                    cache[feature] ?: empty
                }
                if (built.lines.isEmpty()) continue
                if (perf.running) {
                    perf.measure("HUD draw: " + feature.label) { renderLines(context, feature.position, built.lines, built.size) }
                } else {
                    renderLines(context, feature.position, built.lines, built.size)
                }
            }
        }
        TitleOverlay.render(context)
    }

    private const val INLINE_ICON = 17
    /** Small icons: 16 px items drawn at 9 px, plus 1 px space. */
    private const val SMALL_ICON = 10
    private const val SMALL_SCALE = 9f / 16f

    fun lineHeight(line: HudLine) = if (line.icon != null || line.icons.isNotEmpty()) ICON_LINE_HEIGHT else TEXT_LINE_HEIGHT

    private fun lineWidth(line: HudLine): Int {
        val font = mc.font
        var w = font.width(line.text) + (if (line.icon != null) ICON_SIZE else 0) + (if (line.smallIcon != null) SMALL_ICON else 0)
        if (line.icons.isNotEmpty()) w += line.icons.size * INLINE_ICON + font.width(line.suffix)
        return w
    }

    /** Размер блока строк без учёта масштаба. */
    fun size(lines: List<HudLine>): Pair<Int, Int> {
        val font = mc.font
        var width = 0
        var height = 0
        for (line in lines) {
            val w = lineWidth(line)
            if (w > width) width = w
            height += lineHeight(line)
        }
        return width to height
    }

    /** Позиция, ограниченная краями экрана (сам Position не меняется). */
    fun clampedOrigin(position: Position, lines: List<HudLine>, measured: Pair<Int, Int>? = null): Pair<Int, Int> {
        val (w, h) = measured ?: size(lines)
        val screenW = mc.window.guiScaledWidth
        val screenH = mc.window.guiScaledHeight
        val scaledW = (w * position.scale).toInt()
        val scaledH = (h * position.scale).toInt()
        val x = position.x.coerceIn(0, (screenW - scaledW).coerceAtLeast(0))
        val y = position.y.coerceIn(0, (screenH - scaledH).coerceAtLeast(0))
        return x to y
    }

    fun renderLines(context: GuiGraphicsExtractor, position: Position, lines: List<HudLine>, measured: Pair<Int, Int>? = null) {
        val font = mc.font
        val (originX, originY) = clampedOrigin(position, lines, measured)
        val pose = context.pose()
        pose.pushMatrix()
        pose.translate(originX.toFloat(), originY.toFloat())
        pose.scale(position.scale, position.scale)

        var y = 0
        for (line in lines) {
            val height = lineHeight(line)
            var x = 0
            line.icon?.let {
                HudItems.draw(context, it, 0, y + 1)
                x = ICON_SIZE
            }
            line.smallIcon?.let {
                pose.pushMatrix()
                pose.translate(x.toFloat(), y + (height - 9) / 2f)
                pose.scale(SMALL_SCALE, SMALL_SCALE)
                HudItems.draw(context, it, 0, 0)
                pose.popMatrix()
                x += SMALL_ICON
            }
            context.text(font, line.text, x, y + (height - 8) / 2, -1, true)
            if (line.icons.isNotEmpty()) {
                x += font.width(line.text)
                line.icons.forEachIndexed { i, stack ->
                    HudItems.draw(context, stack, x, y + 1)
                    if (i == line.highlight) context.fill(x + 1, y + 17, x + 15, y + 18, 0xFFFFAA00.toInt())
                    x += INLINE_ICON
                }
                context.text(font, line.suffix, x, y + (height - 8) / 2, -1, true)
            }
            y += height
        }
        pose.popMatrix()
    }
}

/** Крупная надпись по центру экрана — замена TitleManager из SkyHanni. */
object TitleOverlay {
    private var text: String? = null
    private var subtitle: String? = null
    private var until = 0L
    private var color = -1

    /** [sub]: smaller line under the title (e.g. the player of a sea creature alert). [argb]: text color. */
    fun show(title: String, durationMillis: Long = 1_500, sub: String? = null, argb: Int = -1) {
        text = title
        subtitle = sub
        until = now() + durationMillis
        color = argb or 0xFF000000.toInt()
    }

    fun render(context: GuiGraphicsExtractor) {
        val title = text ?: return
        if (now() > until) {
            text = null
            return
        }
        val font = mc.font
        // Shrink long titles so they always fit on the screen
        val maxWidth = mc.window.guiScaledWidth * 0.9f
        val scale = minOf(2.5f, maxWidth / font.width(title).coerceAtLeast(1))
        val pose = context.pose()
        pose.pushMatrix()
        pose.translate(mc.window.guiScaledWidth / 2f, mc.window.guiScaledHeight / 2f - 40f)
        pose.scale(scale, scale)
        context.text(font, title, -font.width(title) / 2, -4, color, true)
        pose.popMatrix()
        subtitle?.let { sub ->
            val subScale = minOf(1.25f, maxWidth / font.width(sub).coerceAtLeast(1))
            pose.pushMatrix()
            pose.translate(mc.window.guiScaledWidth / 2f, mc.window.guiScaledHeight / 2f - 40f + 6f * scale + 6f)
            pose.scale(subScale, subScale)
            context.text(font, sub, -font.width(sub) / 2, 0, -1, true)
            pose.popMatrix()
        }
    }
}
