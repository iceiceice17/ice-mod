package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.CropType
import dev.ice.data.SkyBlockData
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen
import net.minecraft.core.component.DataComponents
import net.minecraft.world.item.ItemStack

/**
 * Farming QoL "Replace toolkit icons" - SkyHanni ToolkitCropReplacer (Farming Toolkit -> Replace Menu Icons):
 * in the "Farming Toolkit" menu the tools (slots 10-16, 20-24) show their crop instead, with the tool's
 * name, lore and data (tooltip unchanged). Display only, called from MixinSimpleContainer.getItem.
 */
object ToolkitCropReplacer {
    /** Original tool stack (identity) -> its crop icon. */
    private val cache = java.util.WeakHashMap<ItemStack, ItemStack>()

    @JvmStatic
    fun replaceItem(original: ItemStack, slot: Int): ItemStack {
        if (!Config.farming.replaceToolkitIcons) return original
        if (slot !in 10..16 && slot !in 20..24) return original
        if (original.isEmpty) return original
        val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return original
        if (SkyBlockData.stripColor(screen.title.string).trim() != "Farming Toolkit") return original
        cache[original]?.let { return it }
        val crop = CropType.fromToolId(SkyBlockData.skyBlockId(original)) ?: return original
        val icon = crop.icon.copy()
        icon.set(DataComponents.CUSTOM_NAME, original.hoverName)
        original.get(DataComponents.LORE)?.let { icon.set(DataComponents.LORE, it) }
        original.get(DataComponents.CUSTOM_DATA)?.let { icon.set(DataComponents.CUSTOM_DATA, it) }
        cache[original] = icon
        return icon
    }
}
