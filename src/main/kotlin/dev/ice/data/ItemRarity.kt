package dev.ice.data

import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.item.ItemStack
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap

/** Item rarity from the lore ("§6§lLEGENDARY SWORD"), pets from the name color. Cached per stack. */
enum class ItemRarity(val code: Char, val color: Int, val hypixelColor: Int) {
    NONE('7', 0xAAAAAA, 0xAAAAAA),
    COMMON('f', 0xFFFFFF, 0xFFFFFF),
    UNCOMMON('a', 0x55FF55, 0x21FF2A),
    RARE('9', 0x5555FF, 0x459BFF),
    EPIC('5', 0xAA00AA, 0xA335EE),
    LEGENDARY('6', 0xFFAA00, 0xFFA216),
    MYTHIC('d', 0xFF55FF, 0xFF55FF),
    DIVINE('b', 0x55FFFF, 0x55FFFF),
    SUPREME('4', 0xAA0000, 0x55FFFF),
    ULTIMATE('4', 0xAA0000, 0xD13228),
    SPECIAL('c', 0xFF5555, 0xFF5555),
    VERY_SPECIAL('c', 0xFF5555, 0xD13228);

    val loreName = name.replace('_', ' ')

    companion object {
        private val colorCodes = listOf(
            0x000000 to '0', 0x0000AA to '1', 0x00AA00 to '2', 0x00AAAA to '3', 0xAA0000 to '4', 0xAA00AA to '5',
            0xFFAA00 to '6', 0xAAAAAA to '7', 0x555555 to '8', 0x5555FF to '9', 0x55FF55 to 'a', 0x55FFFF to 'b',
            0xFF5555 to 'c', 0xFF55FF to 'd', 0xFFFF55 to 'e', 0xFFFFFF to 'f',
        )
        private val rarityPattern by lazy {
            Regex("(?:§[\\da-f]§l§ka§r )?(?<rarity>" + entries.joinToString("|") { "(?:§${it.code}§l)+(?:SHINY )?${it.loreName}" } + ")")
        }
        private val petPattern = Regex("§7\\[Lvl \\d+](?: §8\\[.*])? (?<color>§[0-9a-fk-or]).+")
        private val cache: MutableMap<ItemStack, ItemRarity> = Collections.synchronizedMap(WeakHashMap())

        fun of(stack: ItemStack?): ItemRarity {
            if (stack == null || stack.isEmpty) return NONE
            cache[stack]?.let { return it }
            val rarity = read(stack)
            cache[stack] = rarity
            return rarity
        }

        /** The component as legacy text with § codes (color, bold, italic). */
        fun legacy(component: Component): String {
            val parts = runCatching { component.toFlatList() }.getOrNull()
            if (parts.isNullOrEmpty()) return component.string
            val sb = StringBuilder()
            for (part in parts) {
                val style = part.style
                style.color?.value?.let { rgb -> colorCodes.firstOrNull { it.first == rgb }?.let { sb.append('§').append(it.second) } }
                if (style.isBold) sb.append("§l")
                if (style.isItalic) sb.append("§o")
                sb.append(part.string)
            }
            return sb.toString()
        }

        fun detect(lines: List<String>): ItemRarity {
            for (i in lines.indices.reversed()) {
                val text = lines[i]
                rarityPattern.find(text)?.groups?.get("rarity")?.value?.let { found ->
                    val name = SkyBlockData.stripColor(found).substringAfter("SHINY ").trim()
                    entries.firstOrNull { it != NONE && it.loreName == name }?.let { return it }
                }
                val plain = SkyBlockData.stripColor(text).trim().uppercase(Locale.ROOT).removePrefix("SHINY ").trim()
                if (plain.length in 3..16) entries.firstOrNull { it != NONE && it.loreName == plain }?.let { return it }
            }
            return NONE
        }

        private fun read(stack: ItemStack): ItemRarity {
            val lore = stack.get(DataComponents.LORE)?.lines()?.map { legacy(it) }.orEmpty()
            val fromLore = detect(lore)
            if (fromLore != NONE) return fromLore
            val name = legacy(stack.hoverName)
            val petColor = petPattern.find(name)?.groups?.get("color")?.value ?: return NONE
            return entries.firstOrNull { it != NONE && "§${it.code}" == petColor } ?: NONE
        }
    }
}
