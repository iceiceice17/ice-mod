package dev.ice.data

/**
 * Items for "Block Kismet Feather" (Dungeon Profit Tracker), grouped in blocks like the settings window.
 * Items are matched by the name shown in the chest (see [matches]); armor sets are nested blocks of their pieces.
 * Necron's Handle also covers Shiny Necron's Handle (no separate entry).
 * Blocks: Universal (every floor) and one block per floor M1-M7 (F and M floors drop the same items).
 */
object KismetItems {
    sealed class Node(val name: String)
    class Item(name: String) : Node(name)
    class Group(name: String, val children: List<Node>) : Node(name) {
        val items: List<Item> get() = children.flatMap { if (it is Group) it.items else listOf(it as Item) }
    }

    private fun armor(set: String, shiny: Boolean = false): Group {
        val pieces = listOf("Helmet", "Chestplate", "Leggings", "Boots").map { Item("$set $it") }
        val shinyPieces = if (shiny) listOf("Helmet", "Chestplate", "Leggings", "Boots").map { Item("Shiny $set $it") } else emptyList()
        return Group("$set Armor", pieces + shinyPieces)
    }

    val blocks: List<Group> = listOf(
        // Drops on every floor
        Group(
            "Universal",
            listOf(Item("Recombobulator 3000"), Item("Fuming Potato Book")) +
                listOf(Item("Master Skull - Tier 3"), Item("Master Skull - Tier 4"), Item("Master Skull - Tier 5")),
        ),
        Group("M1", listOf(Item("Bonzo's Staff"), Item("Bonzo's Mask"))),
        Group("M2", listOf(Item("Scarf's Studies"), Item("Adaptive Blade"), Item("Adaptive Belt"))),
        Group("M3", listOf(armor("Adaptive"), Item("First Master Star"))),
        Group(
            "M4",
            listOf(
                Item("Spirit Wing"), Item("Spirit Bone"), Item("Spirit Stone"), Item("Spirit Sword"), Item("Spirit Bow"),
                Item("Spirit Mask"), Item("Spirit Boots"), Item("Spirit (Epic)"), Item("Spirit (Legendary)"), Item("Second Master Star"),
            ),
        ),
        Group(
            "M5",
            listOf(
                Item("Shadow Fury"), Item("Livid Dagger"), Item("Last Breath"), armor("Shadow Assassin"),
                Item("Shadow Assassin Cloak"), Item("Warped Stone"), Item("Livid Dye"), Item("Legion I"), Item("Third Master Star"),
            ),
        ),
        Group(
            "M6",
            listOf(
                armor("Necromancer Lord"), Item("Necromancer Sword"), Item("Soulweaver Gloves"), Item("Summoning Ring"),
                Item("Giant's Sword"), Item("Precursor Eye"), Item("Fel Skull"), Item("Giant Killer VII"), Item("Fourth Master Star"),
            ),
        ),
        Group(
            "M7",
            listOf(
                Item("Necron's Handle"), Item("Dark Claymore"), Item("Necron Dye"), armor("Wither", shiny = true),
                Item("Implosion"), Item("Wither Shield"), Item("Shadow Warp"), Item("Auto Recombobulator"),
                Item("Wither Catalyst"), Item("Thunderlord VII"), Item("One For All I"),
                Item("Fifth Master Star"),
            ),
        ),
    )

    val allItems: List<String> get() = blocks.flatMap { it.items }.map { it.name }

    private fun normalize(name: String) = name.lowercase().removeSuffix(" scroll").trim()

    /** Does the chest item [chestName] count as the selected item [itemName]? */
    fun matches(itemName: String, chestName: String): Boolean {
        val chest = normalize(chestName)
        val item = normalize(itemName)
        if (chest == item) return true
        // Necron's Handle covers Shiny Necron's Handle
        return item == "necron's handle" && chest == "shiny necron's handle"
    }
}
