package dev.ice.features

import com.mojang.brigadier.suggestion.Suggestions
import com.mojang.brigadier.suggestion.SuggestionsBuilder
import dev.ice.config.Config
import dev.ice.data.NeuItems
import dev.ice.data.PriceData

/**
 * Misc -> Tab Autocomplete (SkyHanni GetFromSacksTabComplete + Abiphone call tab complete):
 *  - /gfs, /getfromsacks: sack item names ("/gfs oil" + Tab -> "/gfs oil barrel"), from NEU's sack list
 *    and the items read by Sack Display;
 *  - /call: Abiphone contacts (NEU abiphone list).
 * Hooked into Brigadier's suggestions (MixinCommandDispatcher); other commands are left alone.
 */
object TabAutocomplete {
    private val config get() = Config.misc

    private val gfsCommands = setOf("gfs", "getfromsacks")

    @Volatile private var sackNames: List<String>? = null
    private var sackNamesTime = 0L
    @Volatile private var contacts: List<String>? = null

    /** Item names in sacks, lower case; rebuilt every minute (new items read from sacks, item list loaded later). */
    private fun sackNames(): List<String> {
        val now = System.currentTimeMillis()
        sackNames?.let { if (now - sackNamesTime < 60_000) return it }
        val names = LinkedHashSet<String>()
        NeuItems.constant("sacks")?.asJsonObject?.getAsJsonObject("sacks")?.entrySet()?.forEach { (_, sack) ->
            sack.asJsonObject.getAsJsonArray("contents")?.forEach { e ->
                // NEU "INK_SACK-3" = Hypixel "INK_SACK:3"
                val id = e.asString.replace('-', ':')
                PriceData.nameForId(id)?.let { names += it.lowercase() }
            }
        }
        Config.data.sacks.values.forEach { profile -> profile.keys.forEach { names += it.lowercase() } }
        return names.toList().sorted().also {
            if (it.isNotEmpty()) {
                sackNames = it
                sackNamesTime = now
            }
        }
    }

    /** SkyHanni: the "callNames" of a contact, else its name. */
    private fun contacts(): List<String> {
        contacts?.let { return it }
        val json = NeuItems.constant("abiphone")?.asJsonObject ?: return emptyList()
        return json.entrySet().flatMap { (name, info) ->
            info.asJsonObject.getAsJsonArray("callNames")?.map { it.asString.lowercase() } ?: listOf(name.lowercase())
        }.distinct().sorted().also { contacts = it }
    }

    /**
     * Suggestions for [input] (the whole chat line, "/" included) with the cursor at [cursor];
     * null = not ours, Minecraft / the server decide.
     */
    @JvmStatic
    fun suggest(input: String, cursor: Int): Suggestions? {
        if (!config.tabComplete) return null
        val before = input.take(cursor.coerceIn(0, input.length))
        val offset = if (before.startsWith("/")) 1 else 0
        val text = before.substring(offset)
        val space = text.indexOf(' ')
        if (space <= 0) return null
        val command = text.substring(0, space).lowercase()
        val args = text.substring(space + 1)
        val list = when {
            command in gfsCommands && config.tabCompleteGfs -> {
                // Amount already typed ("/gfs oil barrel 64"): nothing to complete
                if (args.matches(Regex(".+ \\d+$"))) return null
                sackNames()
            }
            command == "call" && config.tabCompleteCall -> contacts()
            else -> return null
        }
        if (list.isEmpty()) return null
        // The whole argument is replaced, so names with spaces work ("oil" -> "oil barrel")
        val query = args.trim().lowercase()
        val matches = (list.filter { it.startsWith(query) } + list.filter { !it.startsWith(query) && it.contains(query) }).take(50)
        if (matches.isEmpty()) return null
        val builder = SuggestionsBuilder(before, offset + space + 1)
        matches.forEach { builder.suggest(it) }
        return builder.build()
    }
}
