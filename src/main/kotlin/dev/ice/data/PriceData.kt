package dev.ice.data

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Item prices for the profit trackers, from the public Hypixel API (no API key needed):
 *  - https://api.hypixel.net/v2/skyblock/bazaar            -> Bazaar prices (refreshed every 10 min)
 *  - https://api.hypixel.net/v2/resources/skyblock/items    -> item name -> id, NPC sell price (once)
 *
 * Plain HTTPS requests from a background thread; nothing is sent to the Minecraft server.
 */
object PriceData {
    /** Same choices as SkyHanni: BZ Instant Buy (= Sell Offer price), BZ Instant Sell, NPC Sell. */
    enum class Source(val displayName: String) {
        SELL_OFFER("Bazaar Sell Offer"),
        INSTANT_SELL("Bazaar Instant Sell"),
        NPC("NPC Sell"),
    }

    private const val BAZAAR_URL = "https://api.hypixel.net/v2/skyblock/bazaar"
    private const val ITEMS_URL = "https://api.hypixel.net/v2/resources/skyblock/items"
    private const val BAZAAR_REFRESH = 10 * 60 * 1000L

    private val client: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build()
    }

    /** Bazaar id -> [instant sell price, sell offer price] */
    private val bazaar = ConcurrentHashMap<String, DoubleArray>()
    private val npcPrices = ConcurrentHashMap<String, Double>()
    private val nameToId = ConcurrentHashMap<String, String>()
    private val tiers = ConcurrentHashMap<String, String>()
    private val idToName = ConcurrentHashMap<String, String>()

    /** Tracker keys can be item ids (imported from SkyHanni), e.g. "BOOKWORM_BOOK" or "PESTERMINATOR;1". */
    private val idKeyRegex = Regex("^[A-Z0-9_]+(?:;\\d+)?$")

    fun isIdKey(key: String) = idKeyRegex.matches(key)

    /** Item name from the Hypixel items list, null if unknown (or not loaded yet). */
    fun nameForId(id: String): String? = idToName[id]

    /** Display name for a tracker key: names stay, ids get the item name (or a readable guess). */
    fun displayName(key: String): String {
        if (!isIdKey(key)) return key
        idToName[key]?.let { return it }
        val base = key.substringBefore(';')
        val level = key.substringAfter(';', "").toIntOrNull()
        val pretty = base.removePrefix("ATTRIBUTE_SHARD_").split('_')
            .joinToString(" ") { it.lowercase().replaceFirstChar(Char::uppercase) }
        return when {
            base.startsWith("ATTRIBUTE_SHARD_") -> "$pretty Shard"
            level != null -> "$pretty ${roman(level)}"
            else -> pretty
        }
    }

    private fun roman(n: Int) = listOf("", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X").getOrElse(n) { n.toString() }

    @Volatile private var lastBazaarFetch = 0L
    @Volatile private var itemsLoaded = false
    @Volatile private var fetching = false
    @Volatile var lastError: String? = null
        private set

    val hasPrices get() = bazaar.isNotEmpty()

    /** Call regularly (e.g. every second); fetches only when needed. */
    fun tick() {
        val now = System.currentTimeMillis()
        if (fetching) return
        val needItems = !itemsLoaded
        val needBazaar = now - lastBazaarFetch > BAZAAR_REFRESH
        if (!needItems && !needBazaar) return
        fetching = true
        lastBazaarFetch = now // also throttles retries after an error
        Thread({
            try {
                if (needItems) loadItems()
                if (needBazaar) loadBazaar()
                lastError = null
            } catch (e: Throwable) {
                lastError = e.javaClass.simpleName + (e.message?.let { ": $it" } ?: "")
                if (!itemsLoaded) lastBazaarFetch = System.currentTimeMillis() - BAZAAR_REFRESH + 60_000 // retry in 1 min
            } finally {
                fetching = false
            }
        }, "ICE-Prices").apply { isDaemon = true }.start()
    }

    private fun get(url: String): String {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "ICE-Mod")
            .GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) error("HTTP ${response.statusCode()}")
        return response.body()
    }

    private fun loadItems() {
        val root = JsonParser.parseString(get(ITEMS_URL)).asJsonObject
        for (element in root.getAsJsonArray("items")) {
            val item = element.asJsonObject
            val id = item.get("id")?.asString ?: continue
            val name = item.get("name")?.asString?.replace(colorCode, "")?.trim()
            if (name != null) {
                nameToId.putIfAbsent(name.lowercase(), id)
                idToName[id] = name
            }
            item.get("npc_sell_price")?.let { npcPrices[id] = it.asDouble }
            item.get("tier")?.let { tiers[id] = it.asString }
        }
        itemsLoaded = true
        idCache.clear() // names can now resolve to real ids
    }

    private fun loadBazaar() {
        val root = JsonParser.parseString(get(BAZAAR_URL)).asJsonObject
        val products = root.getAsJsonObject("products")
        for ((id, product) in products.entrySet()) {
            val quick = product.asJsonObject.getAsJsonObject("quick_status") ?: continue
            // quick_status.sellPrice = instant sell; buyPrice = lowest sell offer
            bazaar[id] = doubleArrayOf(quick.get("sellPrice").asDouble, quick.get("buyPrice").asDouble)
        }
    }

    /** Item id for a display name ("Enchanted Potato" -> ENCHANTED_POTATO), with a guess as fallback. */
    /** Name -> id results (the trackers ask for every item many times a second). Cleared when items load. */
    private val idCache = ConcurrentHashMap<String, String>()

    private val gemstone = Regex("^(Rough|Flawed|Fine|Flawless|Perfect) ([A-Za-z]+) Gemstone$")

    fun idForName(name: String): String = idCache.getOrPut(name) { resolveId(name) }

    private fun resolveId(name: String): String {
        if (isIdKey(name)) return name
        val clean = name.replace(colorCode, "").trim()
        manualIds[clean.lowercase()]?.let { return it }
        nameToId[clean.lowercase()]?.let { return it }
        // Enchanted books: "Growth VI" -> GROWTH;6 (Bazaar: ENCHANTMENT_GROWTH_6)
        romanBook.matchEntire(clean)?.let { m ->
            val level = fromRoman(m.groupValues[2])
            if (level > 0) return m.groupValues[1].uppercase().replace(' ', '_').replace("'", "") + ";" + level
        }
        // "Keeled Slug Shard" -> SHARD_KEELED_SLUG (Bazaar id of attribute shards)
        // (NEU attribute_shards first: renamed shards keep their old id - Bogged -> SHARD_SEA_ARCHER)
        if (clean.endsWith(" Shard")) {
            val base = clean.removeSuffix(" Shard")
            return NeuItems.shardBazaarId(base) ?: ("SHARD_" + base.uppercase().replace(' ', '_'))
        }
        // "Fine Ruby Gemstone" -> FINE_RUBY_GEM
        gemstone.matchEntire(clean)?.let { return "${it.groupValues[1].uppercase()}_${it.groupValues[2].uppercase()}_GEM" }
        dyeId(clean)?.let { return it }
        return clean.uppercase().replace(' ', '_').replace("'", "")
    }

    /** Dyes: "Matcha Dye" -> DYE_MATCHA, "Brick Red Dye" -> DYE_BRICK_RED (auction items, priced by lowest BIN). */
    fun dyeId(name: String): String? {
        val clean = name.replace(colorCode, "").trim()
        if (!clean.endsWith(" Dye") || clean.length <= 4) return null
        return "DYE_" + clean.removeSuffix(" Dye").uppercase().replace(' ', '_').replace("'", "").replace("-", "_")
    }

    private val romanBook = Regex("^(.+?) ([IVX]+)$")
    private val colorCode = Regex("§.")
    private val rarityInName = Regex("\\((Common|Uncommon|Rare|Epic|Legendary|Mythic)\\)$")

    private fun fromRoman(text: String): Int {
        val values = mapOf('I' to 1, 'V' to 5, 'X' to 10)
        var total = 0
        for (i in text.indices) {
            val v = values[text[i]] ?: return 0
            val next = if (i + 1 < text.length) values[text[i + 1]] ?: 0 else 0
            total += if (v < next) -v else v
        }
        return total
    }

    /** Names whose id is not simply the name in upper case and not in the items list. */
    private val manualIds = mapOf(
        "tasty cheese" to "CHEESE_FUEL",
        "pesterminator i" to "PESTERMINATOR;1",
        "ultimate sunset i" to "ULTIMATE_SUNSET;1",
        // Duplex is ULTIMATE_REITERATE on the Bazaar (ENCHANTMENT_ULTIMATE_REITERATE_1)
        "duplex i" to "ULTIMATE_REITERATE;1",
        // Renamed from Burningsoul Shard (Apr 2026): the Bazaar id stayed
        "inferno demonlord shard" to "SHARD_BURNINGSOUL",
        // Two items are called "Enchanted Hay Bale": the old ENCHANTED_HAY_BLOCK and the current ENCHANTED_HAY_BALE
        "enchanted hay bale" to "ENCHANTED_HAY_BALE",
        // Renamed shards keep their old Bazaar ids (SHARD_<shard item id>): Pest -> Field Mouse,
        // Cropeetle -> Beetle, Termite -> Earthworm
        "field mouse shard" to "SHARD_PEST",
        "loch emperor shard" to "SHARD_SEA_EMPEROR",
        "bogged shard" to "SHARD_SEA_ARCHER",
        "stridersurfer shard" to "SHARD_STRIDER_SURFER",
        "beetle shard" to "SHARD_CROPEETLE",
        "earthworm shard" to "SHARD_TERMITE",
    )

    /** Rarity color code for an item name: pets "Slug (Epic)" by their rarity, items by their tier. */
    /** Rarity of items the items API gets wrong / doesn't have. */
    private val tierOverrides = mapOf("paragon shard" to "LEGENDARY")

    fun rarityColor(name: String): String {
        val lower = name.lowercase()
        val tier = rarityInName.find(name)?.groupValues?.get(1)?.uppercase()
            ?: tierOverrides[lower]
            // Hunting shards: rarity from NEU's shard list (the items API doesn't know them)
            ?: (if (lower.endsWith(" shard") || lower.endsWith(" shards")) NeuItems.shardRarity(name) else null)
            ?: tiers[idForName(name)]
        return when (tier) {
            "UNCOMMON" -> "§a"
            "RARE" -> "§9"
            "EPIC" -> "§5"
            "LEGENDARY" -> "§6"
            "MYTHIC" -> "§d"
            "DIVINE" -> "§b"
            "SPECIAL", "VERY_SPECIAL" -> "§c"
            else -> "§f"
        }
    }

    /** NPC sell price from the Hypixel items API (npc_sell_price). */
    fun npcPrice(id: String): Double? = npcPrices[id]

    /** Pest rare drops that can only be sold to NPCs: always valued at the NPC price. */
    private val alwaysNpcIds = setOf(
        "SQUEAKY_TOY", "SQUEAKY_MOUSEMAT", "CHIRPING_STEREO", "MANTID_CLAW", "BEADY_EYES", "CLIPPED_WINGS",
        "ATMOSPHERIC_FILTER", "VERMIN_VAPORIZER_GARDEN_CHIP", "BOOKWORM_BOOK", "OVERCLOCKER_3000",
        "LOCUST_LARVA", "WRIGGLING_LARVA", "FIRE_IN_A_BOTTLE",
    )
    private val alwaysNpcNames = setOf(
        "squeaky toy", "squeaky mousemat", "chirping stereo", "mantid claw", "beady eyes", "clipped wings",
        "atmospheric filter", "vermin vaporizer garden chip", "bookworm's favorite book", "overclocker 3000",
        "locust larva", "wriggling larva", "fire in a bottle",
    )

    fun isAlwaysNpc(key: String): Boolean {
        val id = idForName(key)
        val name = displayName(key).lowercase()
        return id.startsWith("VINYL_") || name.endsWith(" vinyl") || id in alwaysNpcIds || name in alwaysNpcNames
    }

    /** Value of one item for the trackers: NPC-only drops at NPC price, everything else by the source. */
    fun trackerPrice(key: String, source: Source): Double? {
        val id = idForName(key)
        if (isAlwaysNpc(key)) return npcPrice(id) ?: price(id, source)
        return price(id, source)
    }

    /** Price per item in coins, or null if unknown (e.g. pets / auction items). */
    /** Is [id] a Bazaar product (books also as "NAME;LEVEL")? */
    fun onBazaar(id: String): Boolean =
        bazaar.containsKey(id) || (id.contains(';') && bazaar.containsKey("ENCHANTMENT_${id.substringBefore(';')}_${id.substringAfter(';')}"))

    /** Bazaar only (no NPC fallback): INSTANT_SELL = top buy order, SELL_OFFER = lowest sell offer. */
    fun bazaarPrice(id: String, source: Source): Double? {
        val bz = bazaar[id] ?: if (id.contains(';')) bazaar["ENCHANTMENT_${id.substringBefore(';')}_${id.substringAfter(';')}"] else null
        return when (source) {
            Source.INSTANT_SELL -> bz?.get(0)
            Source.SELL_OFFER -> bz?.get(1)
            Source.NPC -> null
        }?.takeIf { it > 0 }
    }

    fun price(id: String, source: Source): Double? {
        // Enchanted books are "NAME;LEVEL" in item ids, "ENCHANTMENT_NAME_LEVEL" on the Bazaar
        val bz = bazaar[id] ?: if (id.contains(';')) bazaar["ENCHANTMENT_${id.substringBefore(';')}_${id.substringAfter(';')}"] else null
        val npc = npcPrice(id)
        return when (source) {
            Source.NPC -> npc
            Source.INSTANT_SELL -> bz?.get(0)?.takeIf { it > 0 } ?: npc
            Source.SELL_OFFER -> bz?.get(1)?.takeIf { it > 0 } ?: npc
        }
    }
}
