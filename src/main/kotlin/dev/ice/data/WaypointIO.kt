package dev.ice.data

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.ice.config.Waypoint
import dev.ice.config.WaypointGroup
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Waypoint import / export in the Skyblocker, Skytils and Coleweight formats (port of Wallahi's WaypointIO). */
object WaypointIO {
    enum class Format(val label: String) { SKYBLOCKER("Skyblocker"), SKYTILS("Skytils"), COLEWEIGHT("Coleweight") }

    class ImportException(message: String) : Exception(message)

    private const val SKYBLOCKER_PREFIX = "[Skyblocker-Waypoint-Data-V1]"
    private const val SKYBLOCKER_LEGACY_PREFIX = "[Skyblocker::OrderedWaypoints::v1]"
    private const val SKYTILS_PREFIX = "<Skytils-Waypoint-Data>"
    private val gson = Gson()

    private val islands = linkedMapOf(
        "dynamic" to "Private Island", "garden" to "Garden", "hub" to "Hub", "farming_1" to "The Farming Islands",
        "foraging_1" to "The Park", "combat_1" to "Spider's Den", "combat_2" to "Blazing Fortress", "combat_3" to "The End",
        "crimson_isle" to "Crimson Isle", "mining_1" to "Gold Mine", "mining_2" to "Deep Caverns", "mining_3" to "Dwarven Mines",
        "fishing_1" to "Backwater Bayou", "dungeon_hub" to "Dungeon Hub", "winter" to "Jerry's Workshop", "rift" to "The Rift",
        "dark_auction" to "Dark Auction", "crystal_hollows" to "Crystal Hollows", "dungeon" to "Catacombs", "kuudra" to "Kuudra",
        "mineshaft" to "Mineshaft", "foraging_2" to "Moonglade Marsh", "foraging_3" to "Torrhus Canyon", "safari" to "Critter Safari",
        "lotus_atoll" to "Lotus Atoll", "unknown" to "",
    )

    /** Reads the clipboard text; the format is detected from the text itself. */
    fun parse(text: String, defaultIsland: String): Pair<List<WaypointGroup>, Format> {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) throw ImportException("The clipboard is empty")
        val (groups, format) = try {
            when {
                trimmed.startsWith(SKYBLOCKER_PREFIX) || trimmed.startsWith(SKYBLOCKER_LEGACY_PREFIX) ->
                    fromSkyblocker(trimmed, defaultIsland) to Format.SKYBLOCKER
                trimmed.startsWith(SKYTILS_PREFIX) -> fromSkytils(trimmed, defaultIsland) to Format.SKYTILS
                else -> detect(trimmed, defaultIsland)
            }
        } catch (e: ImportException) {
            throw e
        } catch (e: Exception) {
            throw ImportException("Could not read the waypoints: ${e.message ?: e.javaClass.simpleName}")
        }
        if (groups.sumOf { it.waypoints.size } == 0) throw ImportException("No waypoints found in the ${format.label} data")
        return groups to format
    }

    /** No prefix: JSON / base64 of one of the formats. */
    private fun detect(text: String, defaultIsland: String): Pair<List<WaypointGroup>, Format> {
        val root = JsonParser.parseString(decode(text))
        if (root.isJsonObject && root.asJsonObject.has("categories")) return fromSkytils(text, defaultIsland) to Format.SKYTILS
        val first = when {
            root.isJsonArray && root.asJsonArray.size() > 0 -> root.asJsonArray[0].takeIf { it.isJsonObject }?.asJsonObject
            root.isJsonObject -> root.asJsonObject
            else -> null
        } ?: throw ImportException("not a known waypoint list")
        return when {
            first.has("waypoints") && !first.has("x") -> fromSkyblocker(text, defaultIsland) to Format.SKYBLOCKER
            first.has("options") || first.has("r") -> fromColeweight(text, defaultIsland) to Format.COLEWEIGHT
            else -> fromSkytils(text, defaultIsland) to Format.SKYTILS
        }
    }

    // ---------------- import ----------------

    private fun fromSkyblocker(text: String, defaultIsland: String): List<WaypointGroup> {
        if (text.startsWith(SKYBLOCKER_LEGACY_PREFIX)) return fromSkyblockerLegacy(text, defaultIsland)
        val root = JsonParser.parseString(decode(text.removePrefix(SKYBLOCKER_PREFIX)))
        val array = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject -> JsonArray().also { it.add(root) }
            else -> throw ImportException("not a Skyblocker waypoint list")
        }
        return array.map { skyblockerGroup(it.asJsonObject, defaultIsland) }
    }

    private fun fromSkyblockerLegacy(text: String, defaultIsland: String): List<WaypointGroup> {
        val root = JsonParser.parseString(decode(text.removePrefix(SKYBLOCKER_LEGACY_PREFIX))).asJsonObject
        return root.entrySet().map { (key, value) ->
            val obj = value.asJsonObject
            WaypointGroup().also { g ->
                g.name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: key
                g.island = defaultIsland
                g.ordered = true
                obj.getAsJsonArray("waypoints")?.forEach { e ->
                    val w = e.asJsonObject
                    val (x, y, z) = position(w.get("pos") ?: return@forEach) ?: return@forEach
                    g.waypoints += Waypoint(x, y, z, "", colorComponents(w, 0.5))
                }
            }
        }
    }

    private fun skyblockerGroup(obj: JsonObject, defaultIsland: String) = WaypointGroup().also { g ->
        g.name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "Imported"
        g.island = islandFromId(obj.get("island")?.takeIf { it.isJsonPrimitive }?.asString ?: "", defaultIsland)
        g.ordered = obj.get("ordered")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
        obj.getAsJsonArray("waypoints")?.forEach { e ->
            val w = e.asJsonObject
            val (x, y, z) = position(w.get("pos") ?: return@forEach) ?: return@forEach
            g.waypoints += Waypoint(x, y, z, nameOf(w.get("name")), colorComponents(w, 0.5)).also {
                it.enabled = w.get("shouldRender")?.takeIf { s -> s.isJsonPrimitive }?.asBoolean ?: true
            }
        }
    }

    private fun fromSkytils(text: String, defaultIsland: String): List<WaypointGroup> {
        val payload = if (text.startsWith(SKYTILS_PREFIX)) text.substringAfter(':', "").trim() else text
        val root = JsonParser.parseString(decode(payload))
        val categories = (root as? JsonObject)?.getAsJsonArray("categories")
        if (categories == null) {
            val array = root as? JsonArray ?: throw ImportException("not a Skytils waypoint list")
            return listOf(WaypointGroup().also { g ->
                g.name = "Skytils"
                g.island = defaultIsland
                g.ordered = false
                array.forEach { g.waypoints += skytilsWaypoint(it.asJsonObject) }
            })
        }
        return categories.map { c ->
            val obj = c.asJsonObject
            WaypointGroup().also { g ->
                g.name = obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "Skytils"
                g.island = islandFromId(obj.get("island")?.takeIf { it.isJsonPrimitive }?.asString ?: "", defaultIsland)
                g.ordered = obj.get("ordered")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
                obj.getAsJsonArray("waypoints")?.forEach { g.waypoints += skytilsWaypoint(it.asJsonObject) }
            }
        }
    }

    private fun skytilsWaypoint(obj: JsonObject) = Waypoint(
        intOf(obj, "x"), intOf(obj, "y"), intOf(obj, "z"),
        obj.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: "",
        obj.get("color")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0xCC55FF55.toInt(),
    ).also { it.enabled = obj.get("enabled")?.takeIf { e -> e.isJsonPrimitive }?.asBoolean ?: true }

    private fun fromColeweight(text: String, defaultIsland: String): List<WaypointGroup> {
        val root = JsonParser.parseString(decode(text))
        val array = when {
            root.isJsonArray -> root.asJsonArray
            root.isJsonObject && root.asJsonObject.has("waypoints") -> root.asJsonObject.getAsJsonArray("waypoints")
            else -> throw ImportException("not a Coleweight waypoint list")
        }
        return listOf(WaypointGroup().also { g ->
            g.name = "Coleweight"
            g.island = defaultIsland
            g.ordered = true
            array.forEach { e ->
                val obj = e.asJsonObject
                val name = obj.getAsJsonObject("options")?.get("name")?.takeIf { it.isJsonPrimitive }?.asString ?: ""
                val color = argb(0.5, doubleOf(obj, "r") ?: 0.0, doubleOf(obj, "g") ?: 1.0, doubleOf(obj, "b") ?: 0.0)
                g.waypoints += Waypoint(intOf(obj, "x"), intOf(obj, "y"), intOf(obj, "z"), name, color)
            }
        })
    }

    // ---------------- export ----------------

    fun serialize(groups: List<WaypointGroup>, format: Format): String = when (format) {
        Format.SKYBLOCKER -> {
            val root = JsonArray()
            for (g in groups) {
                val json = JsonObject()
                json.addProperty("name", g.name)
                json.addProperty("island", islandToId(g.island))
                val waypoints = JsonArray()
                for (w in g.waypoints) {
                    val wp = JsonObject()
                    wp.add("pos", JsonArray().also { it.add(w.x); it.add(w.y); it.add(w.z) })
                    wp.add("name", JsonObject().also { it.addProperty("text", w.name) })
                    wp.add("colorComponents", JsonArray().also { it.add(red(w.color)); it.add(green(w.color)); it.add(blue(w.color)) })
                    wp.addProperty("alpha", alpha(w.color))
                    wp.addProperty("shouldRender", w.enabled)
                    waypoints.add(wp)
                }
                json.add("waypoints", waypoints)
                json.addProperty("ordered", g.ordered)
                json.addProperty("renderThroughWalls", true)
                json.addProperty("waypointType", "waypoint")
                root.add(json)
            }
            SKYBLOCKER_PREFIX + encode(gson.toJson(root), gzip = true)
        }
        Format.SKYTILS -> {
            val categories = JsonArray()
            for (g in groups) {
                val json = JsonObject()
                json.addProperty("name", g.name)
                json.addProperty("island", islandToId(g.island))
                json.addProperty("ordered", g.ordered)
                val waypoints = JsonArray()
                for (w in g.waypoints) {
                    val wp = JsonObject()
                    wp.addProperty("x", w.x); wp.addProperty("y", w.y); wp.addProperty("z", w.z)
                    wp.addProperty("name", w.name)
                    wp.addProperty("color", w.color)
                    wp.addProperty("enabled", w.enabled)
                    waypoints.add(wp)
                }
                json.add("waypoints", waypoints)
                categories.add(json)
            }
            encode(gson.toJson(JsonObject().also { it.add("categories", categories) }), gzip = false)
        }
        Format.COLEWEIGHT -> {
            val root = JsonArray()
            for (g in groups) for (w in g.waypoints) {
                val json = JsonObject()
                json.addProperty("x", w.x); json.addProperty("y", w.y); json.addProperty("z", w.z)
                json.addProperty("r", red(w.color)); json.addProperty("g", green(w.color)); json.addProperty("b", blue(w.color))
                json.add("options", JsonObject().also { it.addProperty("name", w.name) })
                root.add(json)
            }
            gson.toJson(root)
        }
    }

    // ---------------- helpers ----------------

    private fun decode(text: String): String {
        val trimmed = text.trim()
        if (trimmed.startsWith("{") || trimmed.startsWith("[")) return trimmed
        val bytes = try {
            Base64.getMimeDecoder().decode(trimmed)
        } catch (e: Exception) {
            throw ImportException("the data is neither JSON nor base64")
        }
        return try {
            if (bytes.size > 2 && bytes[0] == 31.toByte() && bytes[1] == (-117).toByte()) {
                GZIPInputStream(ByteArrayInputStream(bytes)).use { String(it.readAllBytes(), Charsets.UTF_8) }
            } else {
                String(bytes, Charsets.UTF_8)
            }
        } catch (e: Exception) {
            throw ImportException("the gzip data is broken")
        }
    }

    private fun encode(text: String, gzip: Boolean): String {
        val bytes = if (!gzip) text.toByteArray(Charsets.UTF_8) else {
            val out = ByteArrayOutputStream()
            GZIPOutputStream(out).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            out.toByteArray()
        }
        return Base64.getEncoder().encodeToString(bytes)
    }

    private fun normalizeIsland(name: String) = name.lowercase(Locale.ROOT).replace('_', ' ').removePrefix("the ").trim()

    private fun islandFromId(id: String, defaultIsland: String): String {
        if (id.isBlank()) return defaultIsland
        return islands[id.lowercase(Locale.ROOT)]?.ifBlank { defaultIsland } ?: defaultIsland
    }

    private fun islandToId(island: String): String {
        if (island.isBlank()) return "unknown"
        val wanted = normalizeIsland(island)
        return islands.entries.firstOrNull { normalizeIsland(it.value) == wanted }?.key ?: "unknown"
    }

    private fun position(element: JsonElement): Triple<Int, Int, Int>? = try {
        if (element.isJsonArray) {
            val a = element.asJsonArray
            Triple(a[0].asInt, a[1].asInt, a[2].asInt)
        } else {
            val o = element.asJsonObject
            Triple(intOf(o, "x"), intOf(o, "y"), intOf(o, "z"))
        }
    } catch (e: Exception) {
        null
    }

    /** "name": a string or a text component {"text": ..., "extra": [...]}. */
    private fun nameOf(element: JsonElement?): String {
        if (element == null || element.isJsonNull) return ""
        if (element.isJsonPrimitive) return element.asString
        if (!element.isJsonObject) return ""
        val obj = element.asJsonObject
        val sb = StringBuilder(obj.get("text")?.takeIf { it.isJsonPrimitive }?.asString ?: "")
        obj.getAsJsonArray("extra")?.forEach { sb.append(nameOf(it)) }
        return sb.toString()
    }

    private fun colorComponents(obj: JsonObject, defaultAlpha: Double): Int {
        val c = obj.getAsJsonArray("colorComponents")
        if (c == null || c.size() < 3) return argb(defaultAlpha, 0.0, 1.0, 0.0)
        val alpha = obj.get("alpha")?.takeIf { it.isJsonPrimitive }?.asDouble ?: defaultAlpha
        return argb(alpha, c[0].asDouble, c[1].asDouble, c[2].asDouble)
    }

    private fun channel(v: Double) = (v.coerceIn(0.0, 1.0) * 255).toInt()
    private fun argb(a: Double, r: Double, g: Double, b: Double) =
        (channel(a) shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)

    private fun red(c: Int) = (c ushr 16 and 0xFF) / 255.0
    private fun green(c: Int) = (c ushr 8 and 0xFF) / 255.0
    private fun blue(c: Int) = (c and 0xFF) / 255.0
    private fun alpha(c: Int) = (c ushr 24 and 0xFF).let { if (it == 0) 0.5 else it / 255.0 }

    private fun intOf(obj: JsonObject, key: String): Int = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asDouble?.let { Math.floor(it).toInt() } ?: 0
    private fun doubleOf(obj: JsonObject, key: String): Double? = obj.get(key)?.takeIf { it.isJsonPrimitive }?.asDouble
}
