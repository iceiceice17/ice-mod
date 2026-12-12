package dev.ice.data

import net.minecraft.world.item.Item
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items

/** Сокращённая версия CropType из SkyHanni: имя культуры в таб-листе, префикс инструмента и иконка. */
enum class CropType(val cropName: String, val toolPrefix: String, private val iconItem: () -> Item) {
    WHEAT("Wheat", "THEORETICAL_HOE_WHEAT", { Items.WHEAT }),
    CARROT("Carrot", "THEORETICAL_HOE_CARROT", { Items.CARROT }),
    POTATO("Potato", "THEORETICAL_HOE_POTATO", { Items.POTATO }),
    NETHER_WART("Nether Wart", "THEORETICAL_HOE_WARTS", { Items.NETHER_WART }),
    PUMPKIN("Pumpkin", "PUMPKIN_DICER", { Items.CARVED_PUMPKIN }),
    MELON("Melon Slice", "MELON_DICER", { Items.MELON_SLICE }),
    COCOA_BEANS("Cocoa Beans", "COCO_CHOPPER", { Items.COCOA_BEANS }),
    SUGAR_CANE("Sugar Cane", "THEORETICAL_HOE_CANE", { Items.SUGAR_CANE }),
    CACTUS("Cactus", "CACTUS_KNIFE", { Items.CACTUS }),
    MUSHROOM("Mushroom", "FUNGI_CUTTER", { Items.RED_MUSHROOM_BLOCK }),
    SUNFLOWER("Sunflower", "THEORETICAL_HOE_SUNFLOWER", { Items.SUNFLOWER }),
    MOONFLOWER("Moonflower", "THEORETICAL_HOE_SUNFLOWER", { Items.BLUE_ORCHID }),
    WILD_ROSE("Wild Rose", "THEORETICAL_HOE_WILD_ROSE", { Items.ROSE_BUSH }),
    ;

    val icon: ItemStack by lazy { ItemStack(iconItem()) }

    companion object {
        fun getByName(name: String): CropType? = entries.firstOrNull { it.cropName.equals(name, ignoreCase = true) }

        /** Регулярка вида "Wheat|Carrot|..." для паттернов таб-листа. */
        val namePattern: String get() = entries.joinToString("|") { Regex.escape(it.cropName) }

        fun fromToolId(id: String?): CropType? {
            if (id == null) return null
            return entries.firstOrNull { id.startsWith(it.toolPrefix) }
        }
    }
}

object Garden {
    /** Культура инструмента в руке (null, если в руке не фермерский инструмент). */
    val cropInHand: CropType?
        get() {
            val crop = CropType.fromToolId(SkyBlockData.heldItemId) ?: return null
            // У Sunflower и Moonflower общий инструмент — берём ту культуру, что сейчас показывает таб
            if (crop == CropType.SUNFLOWER) {
                val tabCrop = FarmingFortuneTabState.currentCrop
                if (tabCrop == CropType.SUNFLOWER || tabCrop == CropType.MOONFLOWER) return tabCrop
            }
            return crop
        }

    fun hasFarmingToolInHand() = CropType.fromToolId(SkyBlockData.heldItemId) != null

    fun hasVacuumInHand() = SkyBlockData.heldItemId?.contains("VACUUM") == true

    fun hasLassoInHand() = SkyBlockData.heldItemId?.contains("LASSO") == true
}

/** Культура, которую сейчас показывает строка "<Crop> Fortune" в Stats-виджете. */
object FarmingFortuneTabState {
    var currentCrop: CropType? = null
}
