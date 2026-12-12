package dev.ice.features

import com.google.gson.JsonParser
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack

/**
 * Shows used Carrot Candy on pets — only as a tooltip line right under the pet level progress
 * (nothing is drawn on the pet item itself).
 *
 * Data: custom_data "petInfo" JSON -> "candyUsed" (same field SkyHanni reads in SkyBlockItemModifierUtils).
 */
object PetCandyDisplay {
    private const val MAX_CANDY = 10

    /** "Progress to Level 100: 45.2%" / "MAX LEVEL" (the line after it is the XP bar). */
    private val levelLine = Regex("^(?:Progress to Level \\d+:.*|MAX LEVEL)$")

    fun register() {
        ItemTooltipCallback.EVENT.register { stack, _, _, lines -> dev.ice.utils.Perf.measure("tooltips") { addCandyLine(stack, lines) } }
    }

    private fun candyUsed(stack: ItemStack): Int? {
        val tag = stack.get(DataComponents.CUSTOM_DATA)?.copyTag() ?: return null
        val petInfo = tag.getString("petInfo").orElse(null) ?: return null
        return runCatching {
            JsonParser.parseString(petInfo).asJsonObject.get("candyUsed")?.asInt
        }.getOrNull()
    }

    private fun addCandyLine(stack: ItemStack, lines: MutableList<Component>) {
        if (!Config.misc.petCandy.enabled) return
        val candy = candyUsed(stack) ?: return
        if (candy <= 0) return

        val levelIndex = lines.indexOfLast { levelLine.matches(SkyBlockData.stripColor(it.string).trim()) }
        if (levelIndex < 0) return
        // Right after the XP bar that follows the level line (or after the level line if there is no bar)
        val barIndex = levelIndex + 1
        val insertAt = if (barIndex < lines.size && SkyBlockData.stripColor(lines[barIndex].string).isNotBlank()) barIndex + 1 else barIndex
        lines.add(insertAt.coerceAtMost(lines.size), Component.literal("§7§lCarrot Candy: §6§l$candy§7§l/$MAX_CANDY"))
    }
}
