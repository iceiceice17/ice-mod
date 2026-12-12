package dev.ice.render

import com.mojang.blaze3d.platform.Lighting
import com.mojang.blaze3d.vertex.PoseStack
import dev.ice.Ice.mc
import dev.ice.mixin.GuiGraphicsExtractorAccessor
import net.fabricmc.fabric.api.client.rendering.v1.PictureInPictureRendererRegistry
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.navigation.ScreenRectangle
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer
import net.minecraft.client.renderer.SubmitNodeCollector
import net.minecraft.client.renderer.item.TrackingItemStackRenderState
import net.minecraft.client.renderer.state.gui.pip.PictureInPictureRenderState
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import java.util.IdentityHashMap

/**
 * Big item icons drawn at the screen's real resolution: a normal GUI item is drawn into a 16 x guiScale texture and
 * stretched, so a big icon looks blocky. Here every big icon gets its own small texture of its real size
 * (picture-in-picture; Fabric gives each icon of a frame its own renderer). The texture is redrawn only when the
 * icon changes (or every frame for animated ones like the glint).
 */
object BigItems {
    private var registered = false

    fun register() {
        if (registered) return
        registered = true
        PictureInPictureRendererRegistry.register { Renderer() }
    }

    private val states = IdentityHashMap<ItemStack, TrackingItemStackRenderState>()
    private var clearedAt = 0L

    /** Draws [stack] filling the square [x], [y], [size] (GUI coordinates; the current pose's scale / move is applied). */
    fun draw(g: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int, size: Int): Boolean {
        if (!registered || stack.isEmpty || size <= 0) return false
        return runCatching {
            val now = System.currentTimeMillis()
            if (now - clearedAt > 2_000) {
                states.clear()
                clearedAt = now
            }
            val state = states.getOrPut(stack) {
                TrackingItemStackRenderState().also {
                    mc.itemModelResolver.updateForTopItem(it, stack, ItemDisplayContext.GUI, mc.level, null, 0)
                }
            }
            // Pictures ignore the pose: the square is moved / scaled here
            val a = g.pose().transformPosition(org.joml.Vector2f(x.toFloat(), y.toFloat()))
            val b = g.pose().transformPosition(org.joml.Vector2f((x + size).toFloat(), (y + size).toFloat()))
            val x0 = Math.round(a.x); val y0 = Math.round(a.y)
            val side = (Math.round(b.x) - x0).coerceAtLeast(1)
            (g as GuiGraphicsExtractorAccessor).`ice$guiRenderState`().addPicturesInPictureState(
                State(state, loading(stack), x0, y0, x0 + side, y0 + side),
            )
            true
        }.getOrDefault(false)
    }

    /** A head whose skin is still loading: its picture is drawn again every frame until it's there. */
    private fun loading(stack: ItemStack): Boolean {
        val profile = stack.get(net.minecraft.core.component.DataComponents.PROFILE) ?: return false
        return runCatching { !mc.playerSkinRenderCache().lookup(profile).isDone }.getOrDefault(false)
    }

    /** Starts loading the skin of a head now (before it is shown), so it doesn't appear as Steve first. */
    fun preload(stack: ItemStack) {
        val profile = stack.get(net.minecraft.core.component.DataComponents.PROFILE) ?: return
        runCatching { mc.playerSkinRenderCache().lookup(profile) }
    }

    class State(val item: TrackingItemStackRenderState, val loading: Boolean, val x0: Int, val y0: Int, val x1: Int, val y1: Int) : PictureInPictureRenderState {
        override fun x0() = x0
        override fun y0() = y0
        override fun x1() = x1
        override fun y1() = y1
        /** One model unit (a whole item) = the square's size. */
        override fun scale() = (x1 - x0).toFloat()
        override fun scissorArea(): ScreenRectangle? = null
        override fun bounds(): ScreenRectangle? = PictureInPictureRenderState.getBounds(x0, y0, x1, y1, null)
    }

    class Renderer : PictureInPictureRenderer<State>() {
        private var drawn: Any? = null
        private var drawnLoading = false

        override fun getRenderStateClass() = State::class.java

        override fun renderToTexture(state: State, poseStack: PoseStack, collector: SubmitNodeCollector) {
            poseStack.scale(1f, -1f, -1f)
            mc.gameRenderer.lighting().setupFor(if (state.item.usesBlockLight()) Lighting.Entry.ITEMS_3D else Lighting.Entry.ITEMS_FLAT)
            state.item.submit(poseStack, collector, 0xF000F0, OverlayTexture.NO_OVERLAY, 0)
            drawn = state.item.modelIdentity
            drawnLoading = state.loading
        }

        override fun textureIsReadyToBlit(state: State) =
            !state.item.isAnimated && !state.loading && !drawnLoading && state.item.modelIdentity == drawn

        override fun getTranslateY(height: Int, guiScale: Int) = height / 2f

        override fun getTextureLabel() = "ice_big_item"
    }
}
