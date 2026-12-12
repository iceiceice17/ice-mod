package dev.ice.render

import dev.ice.Ice.mc
import dev.ice.mixin.GuiGraphicsExtractorAccessor
import dev.ice.utils.now
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.item.TrackingItemStackRenderState
import net.minecraft.client.renderer.state.gui.GuiItemRenderState
import net.minecraft.world.item.ItemDisplayContext
import net.minecraft.world.item.ItemStack
import org.joml.Matrix3x2f
import java.util.IdentityHashMap

/**
 * HUD icons without resolving the item model every frame: context.item() builds a new render state (model lookup,
 * components, head skins) for each icon each frame; HUD icons are the same ItemStack objects for a while, so their
 * resolved state is kept for a second and only resubmitted. Falls back to context.item() if anything fails.
 */
object HudItems {
    private const val KEEP_MS = 1_000L

    private val states = IdentityHashMap<ItemStack, TrackingItemStackRenderState>()
    private var clearedAt = 0L
    private var broken = false

    fun draw(context: GuiGraphicsExtractor, stack: ItemStack, x: Int, y: Int) {
        if (stack.isEmpty) return
        if (broken) {
            context.item(stack, x, y)
            return
        }
        try {
            val time = now()
            if (time - clearedAt > KEEP_MS) {
                states.clear()
                clearedAt = time
            }
            val state = states.getOrPut(stack) {
                TrackingItemStackRenderState().also {
                    mc.itemModelResolver.updateForTopItem(it, stack, ItemDisplayContext.GUI, mc.level, mc.player, 0)
                }
            }
            (context as GuiGraphicsExtractorAccessor).`ice$guiRenderState`()
                .addItem(GuiItemRenderState(Matrix3x2f(context.pose()), state, x, y, null))
        } catch (e: Throwable) {
            broken = true
            states.clear()
            context.item(stack, x, y)
        }
    }
}
