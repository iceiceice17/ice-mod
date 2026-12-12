package dev.ice.data

import com.google.gson.JsonParser
import java.util.Locale

/**
 * Enchantments: lore name, the "good" level and the max level, by name / NBT key (assets/ice/enchants.json,
 * SkyHanni's Enchants list). For Enchant Colors and Enchant Book Labels.
 */
object EnchantData {
    class Info(val type: String, val loreName: String, val goodLevel: Int, val maxLevel: Int) {
        val ultimate get() = type == "ULTIMATE"
    }

    /** Level band: max level, above good, the good level, below it. */
    enum class Band { MAX, HIGH, NORMAL, BAD }

    private val byName = HashMap<String, Info>()
    private val byNbt = HashMap<String, Info>()
    @Volatile private var loaded = false
    private val spaces = Regex("\\s+")

    fun normalize(name: String): String = name.lowercase(Locale.ROOT).replace("'", "").replace('’', ' ')
        .replace('_', ' ').replace('-', ' ').replace(spaces, " ").trim()

    fun info(name: String): Info? {
        ensureLoaded()
        return byName[normalize(name)]
    }

    fun infoByNbt(nbtName: String): Info? {
        ensureLoaded()
        return byNbt[normalize(nbtName)]
    }

    fun band(info: Info, level: Int): Band = when {
        level >= info.maxLevel -> Band.MAX
        level > info.goodLevel -> Band.HIGH
        level == info.goodLevel -> Band.NORMAL
        else -> Band.BAD
    }

    @Synchronized
    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        runCatching {
            val stream = EnchantData::class.java.getResourceAsStream("/assets/ice/enchants.json") ?: return
            val root = stream.bufferedReader().use { JsonParser.parseReader(it).asJsonObject }
            for ((type, list) in root.entrySet()) {
                for ((key, element) in list.asJsonObject.entrySet()) {
                    val o = element.asJsonObject
                    val loreName = o.get("loreName")?.asString ?: continue
                    val good = o.get("goodLevel")?.asInt ?: 0
                    val max = o.get("maxLevel")?.asInt ?: 0
                    if (max <= 0) continue
                    val info = Info(type, loreName, good, max)
                    byName[normalize(key)] = info
                    byName[normalize(loreName)] = info
                    o.get("nbtName")?.asString?.let { byNbt[normalize(it)] = info }
                }
            }
        }
    }
}
