package dev.ice.features

import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.TextColor

/**
 * Foraging -> Foraging QoL -> Tree Gifts hider (like SkyHanni ForagingTracker "displayTreeGifts"): the
 * "TREE GIFT" block after a tree is cut on Galatea or in Torrhus Canyon is hidden, every line of it:
 *   ▬▬▬ (dark green, bold) / TREE GIFT / You helped cut 100% of the Fig Tree. / +5 rewards gained! /
 *   [BONUS GIFT + its drops] / ▬▬▬
 * It opens only with the dark green line on Galatea (corpse loot and others use ▬ lines too).
 * Hidden lines are still read by the mod first.
 */
object TreeGiftHider {
    private val separator = Regex("^▬{64}$")
    private val darkGreen = TextColor.fromLegacyFormat(ChatFormatting.DARK_GREEN)

    private var open = false
    private var openedAt = 0L
    private var lines = 0
    /** Inside the "BONUS GIFT" part of the block. */
    private var inBonus = false

    /** Parts of the block (gear): key -> label. */
    val parts = listOf(
        "frame" to "Lines ▬▬▬ and the \"TREE GIFT\" title",
        "cut" to "You helped cut ... of the ... Tree",
        "rewards" to "+N rewards gained!",
        "bonus" to "BONUS GIFT and its drops",
        "phantom" to "A ... fell from the Tree!",
    )

    fun isHidden(key: String) = Config.data.foraging.treeGiftHidden[key] ?: true

    private val cutPattern = Regex("^You helped cut .+ of the .+ Tree\\.?$")
    private val rewardsPattern = Regex("^\\+[\\d,]+ rewards gained!.*$")
    private val phantomPattern = Regex("^A .+ fell from the Tree!$")

    /** Which part a line of the open block is. */
    private fun partOf(clean: String): String = when {
        separator.matches(clean) -> "frame"
        clean == "TREE GIFT" -> "frame"
        clean == "BONUS GIFT" -> { inBonus = true; "bonus" }
        phantomPattern.matches(clean) -> "phantom"
        cutPattern.matches(clean) -> "cut"
        rewardsPattern.matches(clean) -> "rewards"
        inBonus -> "bonus"
        else -> "frame"
    }

    /** Galatea: Moonglade Marsh and the other Galatea areas in the tab list. */
    private fun onGalatea(): Boolean {
        val island = SkyBlockData.currentIsland?.lowercase() ?: return false
        // Galatea (Moonglade Marsh) and Torrhus Canyon have the gift trees
        return island.contains("galatea") || island.contains("moonglade") || island.contains("torrhus")
    }

    private fun isDarkGreen(message: Component): Boolean {
        if (message.string.contains("§2")) return true
        val parts = runCatching { message.toFlatList() }.getOrNull().orEmpty() + message
        return parts.any { it.style.color == darkGreen && it.string.contains('▬') }
    }

    /** Called for every chat message: true = don't show it. */
    fun shouldHide(message: Component): Boolean {
        val clean = SkyBlockData.stripColor(message.string).trim()
        val isSeparator = separator.matches(clean)
        // Never stays open forever (a lost closing line): 3 s / 30 lines at most
        if (open && (System.currentTimeMillis() - openedAt > 3_000 || lines > 30)) open = false
        if (!Config.data.foraging.hideTreeGifts) {
            open = false
            return false
        }
        if (open) {
            lines++
            val part = partOf(clean)
            if (isSeparator) open = false
            return isHidden(part)
        }
        if (isSeparator && onGalatea() && isDarkGreen(message)) {
            open = true
            openedAt = System.currentTimeMillis()
            lines = 0
            inBonus = false
            return isHidden("frame")
        }
        return false
    }
}
