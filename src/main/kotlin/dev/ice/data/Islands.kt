package dev.ice.data

/**
 * Острова SkyBlock — названия как в строке "Area: ..." таб-листа (из IslandType в SkyHanni).
 * Для данжей Hypixel пишет "Dungeon: Catacombs", поэтому Catacombs тоже тут.
 */
object Islands {
    val all: List<String> = listOf(
        "Private Island",
        "Hub",
        "Dark Auction",
        "Jerry's Workshop",
        "The Farming Islands",
        "Garden",
        "Gold Mine",
        "Deep Caverns",
        "Dwarven Mines",
        "Crystal Hollows",
        "Mineshaft",
        "Backwater Bayou",
        "Lotus Atoll",
        "The Park",
        "Moonglade Marsh",
        "Torrhus Canyon",
        "Spider's Den",
        "The End",
        "Crimson Isle",
        "Dungeon Hub",
        "Catacombs",
        "Kuudra",
        "The Rift",
        "Critter Safari",
    )

    /** Работает ли бинд с таким списком островов на текущем острове. Пустой список — везде. */
    fun matches(selected: List<String>): Boolean {
        if (selected.isEmpty()) return true
        val current = SkyBlockData.currentIsland ?: return false
        return selected.any { it.equals(current, ignoreCase = true) }
    }

    /** Краткая подпись для кнопки в меню. */
    fun label(selected: List<String>): String = when (selected.size) {
        0 -> "None (all)"
        1 -> selected[0]
        else -> "${selected.size} islands"
    }
}
