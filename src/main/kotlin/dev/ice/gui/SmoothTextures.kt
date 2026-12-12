package dev.ice.gui

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.renderpearl.api.textures.FilterMode
import dev.ice.Ice.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier

/**
 * Anti-aliased GUI shapes: big white textures with soft edges, drawn scaled down with linear filtering
 * and tinted, so switches are smooth instead of pixel steps.
 */
object SmoothTextures {
    val TRACK: Identifier = Identifier.fromNamespaceAndPath("ice", "textures/gui/switch_track.png")
    val KNOB: Identifier = Identifier.fromNamespaceAndPath("ice", "textures/gui/switch_knob.png")
    private const val TRACK_W = 208
    private const val TRACK_H = 80
    private const val KNOB_S = 64

    /** Every time (a map lookup): a resource reload makes a new texture with the default sampler. */
    private fun ensureLinear(id: Identifier) {
        runCatching {
            val texture = mc.textureManager.getTexture(id)
            (texture as dev.ice.mixin.AbstractTextureAccessor).`ice$setSampler`(RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR))
        }
    }

    /** A smooth pill (rounded both ends) of [w] x [h]. */
    fun pill(g: GuiGraphicsExtractor, x: Int, y: Int, w: Int, h: Int, color: Int) {
        ensureLinear(TRACK)
        g.blit(RenderPipelines.GUI_TEXTURED, TRACK, x, y, 0f, 0f, w, h, TRACK_W, TRACK_H, TRACK_W, TRACK_H, color)
    }

    /** A smooth circle of [size] at [x], [y]. */
    fun circle(g: GuiGraphicsExtractor, x: Int, y: Int, size: Int, color: Int) {
        ensureLinear(KNOB)
        g.blit(RenderPipelines.GUI_TEXTURED, KNOB, x, y, 0f, 0f, size, size, KNOB_S, KNOB_S, KNOB_S, KNOB_S, color)
    }

    /**
     * A smooth rounded rectangle: the 4 corners are quarters of the round texture (soft edge), the rest plain fills.
     * 7 draws per rectangle, whatever the size.
     */
    fun round(g: GuiGraphicsExtractor, x1: Int, y1: Int, x2: Int, y2: Int, color: Int, r: Int) {
        val rr = r.coerceAtMost(minOf(x2 - x1, y2 - y1) / 2).coerceAtLeast(0)
        if (rr == 0) {
            g.fill(x1, y1, x2, y2, color)
            return
        }
        ensureLinear(KNOB)
        val half = KNOB_S / 2
        g.blit(RenderPipelines.GUI_TEXTURED, KNOB, x1, y1, 0f, 0f, rr, rr, half, half, KNOB_S, KNOB_S, color)
        g.blit(RenderPipelines.GUI_TEXTURED, KNOB, x2 - rr, y1, half.toFloat(), 0f, rr, rr, half, half, KNOB_S, KNOB_S, color)
        g.blit(RenderPipelines.GUI_TEXTURED, KNOB, x1, y2 - rr, 0f, half.toFloat(), rr, rr, half, half, KNOB_S, KNOB_S, color)
        g.blit(RenderPipelines.GUI_TEXTURED, KNOB, x2 - rr, y2 - rr, half.toFloat(), half.toFloat(), rr, rr, half, half, KNOB_S, KNOB_S, color)
        g.fill(x1 + rr, y1, x2 - rr, y2, color)
        g.fill(x1, y1 + rr, x1 + rr, y2 - rr, color)
        g.fill(x2 - rr, y1 + rr, x2, y2 - rr, color)
    }
}
