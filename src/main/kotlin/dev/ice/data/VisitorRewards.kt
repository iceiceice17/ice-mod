package dev.ice.data

import dev.ice.data.KismetItems.Group
import dev.ice.data.KismetItems.Item

/**
 * Rare Garden visitor rewards for "Block Refusing Visitor Rewards" (SkyHanni VisitorReward list), grouped in blocks.
 * Matched by name in the "Rewards:" part of the "Accept Offer" lore.
 */
object VisitorRewards {
    val blocks: List<Group> = listOf(
        Group("Enchantments", listOf(Item("Dedication IV"), Item("Cultivating I"), Item("Replenish I"), Item("Delicate V"))),
        Group("Dyes", listOf(Item("Brass Dye"), Item("Wild Strawberry Dye"))),
        Group("Garden Chips", listOf(Item("Hypercharge Chip"), Item("Quickdraw Chip"))),
        Group(
            "Equipment",
            listOf(
                Item("Green Bandana"), Item("Space Helmet"),
                Group("Velvet Suit", listOf(Item("Velvet Top Hat"), Item("Cashmere Jacket"), Item("Satin Trousers"), Item("Oxford Shoes"))),
            ),
        ),
        Group(
            "Voter's Badges",
            listOf(Item("Voter's Badge"), Item("VIP Voter's Badge"), Item("Elite Voter's Badge"), Item("Supreme Voter's Badge")),
        ),
        Group("Skins", listOf(Item("Astronaut Minion Skin"), Item("Fast Food Barn Skin"), Item("Jelly Garden Greenhouse Skin"))),
        Group(
            "Other",
            listOf(
                Item("Overgrown Grass"), Item("Flowering Bouquet"), Item("Music Rune"), Item("Farming Exp Boost"),
                Item("Harvest Harbinger V"), Item("Jungle Key"), Item("Fruit Bowl"), Item("Unfulfilled Jerryseed"),
                Item("Carnival Ticket"), Item("Visitors' Gratitude"), Item("Farming Contest Display"),
            ),
        ),
    )

    /** SkyHanni's default "Items" list. */
    val defaults: Set<String> = setOf(
        "Overgrown Grass", "Green Bandana", "Dedication IV", "Music Rune", "Space Helmet",
        "Cultivating I", "Replenish I", "Brass Dye", "Farming Exp Boost", "Wild Strawberry Dye",
    )

    private val prefix = Regex("^[^A-Za-z0-9]*(?:\\d[\\d,]*x?\\s+)?[^A-Za-z0-9]*")
    private val amountSuffix = Regex("\\s+x\\d+$")
    private val roman = Regex("\\s+[IVX]+$")
    /** Potions show "Potion" after the name ("Harvest Harbinger V Potion"), the list has none. */
    private val potionSuffix = Regex("\\s+(?:Splash\\s+)?Potion$", RegexOption.IGNORE_CASE)

    /** Does the reward line [line] (e.g. "+1x Dedication IV", "+◆ Music Rune I", "Harvest Harbinger V Potion") name [itemName]? */
    fun matches(itemName: String, line: String): Boolean {
        val reward = line.trim().replace(prefix, "").replace(amountSuffix, "").trim().replace(potionSuffix, "")
        if (reward.equals(itemName, ignoreCase = true)) return true
        // Runes show their level ("Music Rune I"), the list has none
        return reward.replace(roman, "").equals(itemName, ignoreCase = true) && !itemName.contains(roman)
    }
}
