package dev.ice.data

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.mojang.authlib.GameProfile
import com.mojang.authlib.properties.Property
import com.mojang.authlib.properties.PropertyMap
import dev.ice.Ice.mc
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.item.component.ResolvableProfile
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * Real SkyBlock item icons from the NEU item repository (the one SkyHanni uses):
 * raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/items/<ID>.json.
 * Each item is downloaded once, the first time an icon is needed, and kept in "config/ICE/Item Icons/icons.json".
 *
 * Old textures first: in July 2026 NEU switched ~1300 items to Hypixel's resource pack models ("hypixel_skyblock:...",
 * often with a plain paper as the item). Their look from before that (skull skin / vanilla item, NEU repo at
 * 2026-07-04) is bundled in assets/ice/legacy_icons.json and used first. Items with a real old item ("ghast_tear",
 * "bow") show that item. Only items that never had an old look (newer than the resource pack) use Hypixel's
 * model - when the pack is loaded.
 * Until it's loaded (or for items NEU doesn't know) the caller shows its own look-alike icon.
 */
object NeuItems {
    private const val BASE = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/items/"

    /** What is saved per item; [item] empty = NEU doesn't have it. */
    class IconData(
        var item: String = "",
        var model: String = "",
        var texture: String = "",
        var glint: Boolean = false,
    )

    private val gson = Gson()
    private val file get() = FabricLoader.getInstance().configDir.resolve("ICE").resolve("Item Icons").resolve("icons.json")
    private val data = ConcurrentHashMap<String, IconData>()
    private val requested = ConcurrentHashMap.newKeySet<String>()
    private val stacks = HashMap<String, ItemStack>()
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
    /** Saving and the constants: one at a time. */
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "ICE-Item-Icons").apply { isDaemon = true } }
    /** Icon downloads in parallel: the profile viewer asks for hundreds at once. */
    private val downloads = Executors.newFixedThreadPool(8) { Thread(it, "ICE-Item-Icons-Download").apply { isDaemon = true } }
    @Volatile private var loaded = false
    @Volatile private var dirty = false
    private var lastSave = 0L

    private fun load() {
        if (loaded) return
        loaded = true
        runCatching {
            val f = file
            if (Files.exists(f)) {
                val type = object : TypeToken<Map<String, IconData>>() {}.type
                val map: Map<String, IconData>? = gson.fromJson(Files.readString(f), type)
                map?.forEach { (k, v) -> data[k] = v }
            }
        }
    }

    private fun save() {
        dirty = false
        val copy = HashMap(data)
        executor.execute {
            runCatching {
                Files.createDirectories(file.parent)
                Files.writeString(file, gson.toJson(copy))
            }
        }
    }

    /** The icon of SkyBlock item [id] ("WOLF_TOOTH", "BITE_RUNE;1", "GHOUL;4"), or null while it isn't known (yet). */
    fun icon(id: String): ItemStack? {
        load()
        if (dirty && System.currentTimeMillis() - lastSave > 5_000) {
            lastSave = System.currentTimeMillis()
            save()
        }
        stacks[id]?.let { return it }
        legacy[id]?.let { old ->
            val stack = runCatching { build(old) }.getOrNull() ?: return@let
            stacks[id] = stack
            return stack
        }
        val info = data[id]
        if (info == null) {
            if (requested.add(id)) downloads.execute { fetch(id) }
            return null
        }
        if (info.item.isEmpty()) return null
        val stack = runCatching { build(info) }.getOrNull() ?: return null
        stacks[id] = stack
        return stack
    }

    /** Starts downloading the icons of [ids] that aren't known yet (all at once, in parallel), without building them. */
    fun prefetch(ids: Collection<String>) {
        load()
        for (id in ids) {
            if (id.isBlank() || stacks.containsKey(id) || legacy.containsKey(id) || data.containsKey(id)) continue
            if (requested.add(id)) downloads.execute { fetch(id) }
        }
    }

    /** Old (pre-resource-pack) icons: id -> look, see the class comment. */
    private val legacy: Map<String, IconData> by lazy {
        val result = HashMap<String, IconData>()
        runCatching {
            val stream = NeuItems::class.java.getResourceAsStream("/assets/ice/legacy_icons.json") ?: return@runCatching
            val json = stream.use { JsonParser.parseString(String(it.readAllBytes(), Charsets.UTF_8)).asJsonObject }
            for ((id, value) in json.entrySet()) {
                val o = value.asJsonObject
                val info = IconData()
                val hash = o.get("t")?.asString
                when {
                    hash != null -> {
                        info.item = "player_head"
                        val skin = "{\"textures\":{\"SKIN\":{\"url\":\"http://textures.minecraft.net/texture/$hash\"}}}"
                        info.texture = java.util.Base64.getEncoder().encodeToString(skin.toByteArray())
                    }
                    o.has("m") -> info.item = o.get("m").asString
                    else -> info.item = modernId(o.get("i")?.asString ?: "paper", o.get("d")?.asInt ?: 0)
                }
                info.glint = o.has("g")
                result[id] = info
            }
        }
        result
    }

    private val modelPattern = Regex("ItemModel:\"([a-z0-9_.-]+):([a-z0-9_./-]+)\"")
    private val texturePattern = Regex("Value:\"([A-Za-z0-9+/=]+)\"")

    private fun fetch(id: String) {
        try {
            val url = BASE + URLEncoder.encode(id, Charsets.UTF_8).replace("+", "%20") + ".json"
            val request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(20)).header("User-Agent", "ICE-Mod").GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() == 404) {
                data[id] = IconData()
                dirty = true
                return
            }
            if (response.statusCode() != 200) {
                requested.remove(id) // try again later
                return
            }
            val json = JsonParser.parseString(response.body()).asJsonObject
            val nbt = json.get("nbttag")?.asString.orEmpty()
            val legacy = json.get("itemid")?.asString.orEmpty().removePrefix("minecraft:")
            val damage = json.get("damage")?.asInt ?: 0
            val model = modelPattern.find(nbt)
            val info = IconData()
            info.glint = nbt.contains("ench:[")
            info.texture = texturePattern.find(nbt)?.groupValues?.get(1).orEmpty()
            when {
                info.texture.isNotEmpty() -> info.item = "player_head"
                model != null && model.groupValues[1] == "minecraft" -> info.item = model.groupValues[2]
                else -> {
                    info.item = modernId(legacy, damage)
                    // Hypixel's model only for items without an old look (NEU puts a paper there)
                    if (model != null && info.item == "paper") info.model = model.groupValues[1] + ":" + model.groupValues[2]
                }
            }
            data[id] = info
            dirty = true
        } catch (e: Throwable) {
            requested.remove(id)
        }
    }

    private fun build(info: IconData): ItemStack? {
        val item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("minecraft", info.item))
        if (item == Items.AIR) return null
        val stack = ItemStack(item)
        if (info.texture.isNotEmpty()) {
            val properties = PropertyMap(com.google.common.collect.ImmutableMultimap.of("textures", Property("textures", info.texture)))
            val profile = GameProfile(UUID.nameUUIDFromBytes(info.texture.toByteArray()), "ICE", properties)
            stack.set(DataComponents.PROFILE, ResolvableProfile.createResolved(profile))
        }
        // Hypixel's own model, only for items without an old look and when its resource pack has it
        // (else the item would show as missing)
        if (info.model.isNotEmpty() && info.item == "paper") {
            val id = Identifier.tryParse(info.model)
            if (id != null && hasItemModel(id)) stack.set(DataComponents.ITEM_MODEL, id)
        }
        if (info.glint) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        return stack
    }

    /** assets/<namespace>/items/<path>.json exists (item model definition, 1.21.4+). */
    private fun hasItemModel(id: Identifier): Boolean = runCatching {
        mc.resourceManager.getResource(Identifier.fromNamespaceAndPath(id.namespace, "items/" + id.path + ".json")).isPresent
    }.getOrDefault(false)

    // ---------------- NEU constants (shards, sacks, abiphone) ----------------

    private const val CONSTANTS = "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/constants/"
    private val constants = ConcurrentHashMap<String, com.google.gson.JsonElement>()
    private val constantRequested = ConcurrentHashMap.newKeySet<String>()

    /**
     * A NEU constants file ("sacks", "abiphone", "attribute_shards"): downloaded once per game start,
     * the last copy is kept on disk for when GitHub can't be reached. null until it's there.
     */
    fun constant(name: String): com.google.gson.JsonElement? {
        constants[name]?.let { return it }
        if (constantRequested.add(name)) executor.execute { fetchConstant(name) }
        return null
    }

    private fun fetchConstant(name: String) {
        val cache = file.parent.resolve("$name.json")
        try {
            val request = HttpRequest.newBuilder(URI.create("$CONSTANTS$name.json")).timeout(Duration.ofSeconds(30)).header("User-Agent", "ICE-Mod").GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() != 200) error("HTTP ${response.statusCode()}")
            constants[name] = JsonParser.parseString(response.body())
            runCatching {
                Files.createDirectories(cache.parent)
                Files.writeString(cache, response.body())
            }
        } catch (e: Throwable) {
            runCatching { if (Files.exists(cache)) constants[name] = JsonParser.parseString(Files.readString(cache)) }
        }
    }

    @Volatile private var shardIds: Map<String, String>? = null
    @Volatile private var shardBazaarIds: Map<String, String>? = null

    /**
     * Hunting shard name ("Cinderbat", case ignored) -> Bazaar id ("SHARD_CINDER_BAT"): the id isn't always the
     * name with underscores.
     */
    fun shardBazaarId(displayName: String): String? {
        val map = shardBazaarIds ?: run {
            val json = constant("attribute_shards")?.asJsonObject ?: return null
            json.getAsJsonArray("attributes").mapNotNull { e ->
                val o = e.asJsonObject
                val name = o.get("displayName")?.asString ?: return@mapNotNull null
                val bz = o.get("bazaarName")?.asString ?: return@mapNotNull null
                name.lowercase() to bz
            }.toMap().also { shardBazaarIds = it }
        }
        return map[displayName.trim().lowercase()]
    }

    private var shardRarities: Map<String, String>? = null

    /** Hunting shard rarity by its name ("Bogged" / "Bogged Shard" -> "RARE"), null until the shard list is loaded. */
    fun shardRarity(name: String): String? {
        val map = shardRarities ?: run {
            val json = constant("attribute_shards")?.asJsonObject ?: return null
            json.getAsJsonArray("attributes").mapNotNull { e ->
                val o = e.asJsonObject
                val n = o.get("displayName")?.asString ?: return@mapNotNull null
                val r = o.get("rarity")?.asString ?: return@mapNotNull null
                n.lowercase() to r
            }.toMap().also { shardRarities = it }
        }
        return map[name.trim().lowercase().removeSuffix(" shards").removeSuffix(" shard").trim()]
    }

    /** Hunting shard: Bazaar id ("SHARD_GOLDEN_GHOUL") -> NEU item ("ATTRIBUTE_SHARD_MIDAS_TOUCH;1"). */
    fun shardItemId(bazaarId: String): String? {
        val map = shardIds ?: run {
            val json = constant("attribute_shards")?.asJsonObject ?: return null
            json.getAsJsonArray("attributes").mapNotNull { e ->
                val o = e.asJsonObject
                val bz = o.get("bazaarName")?.asString ?: return@mapNotNull null
                val id = o.get("internalName")?.asString ?: return@mapNotNull null
                bz to id
            }.toMap().also { shardIds = it }
        }
        return map[bazaarId]
    }

    /** Resource packs changed: Hypixel's models may be there now (or gone). */
    fun clearBuilt() = stacks.clear()

    private val dyeColors = listOf(
        "ink_sac", "red_dye", "green_dye", "cocoa_beans", "lapis_lazuli", "purple_dye", "cyan_dye", "light_gray_dye",
        "gray_dye", "pink_dye", "lime_dye", "yellow_dye", "light_blue_dye", "magenta_dye", "orange_dye", "bone_meal",
    )
    private val colors = listOf(
        "white", "orange", "magenta", "light_blue", "yellow", "lime", "pink", "gray",
        "light_gray", "cyan", "purple", "blue", "brown", "green", "red", "black",
    )

    /** 1.8 item id + damage (NEU "itemid") -> modern id, for items without a vanilla "ItemModel". */
    private fun modernId(legacy: String, damage: Int): String = when (legacy) {
        "skull" -> listOf("skeleton_skull", "wither_skeleton_skull", "zombie_head", "player_head", "creeper_head", "dragon_head").getOrElse(damage) { "player_head" }
        "dye" -> dyeColors.getOrElse(damage) { "white_dye" }
        "wool", "carpet", "stained_glass", "stained_glass_pane" -> colors.getOrElse(damage) { "white" } + "_" + legacy
        "stained_hardened_clay" -> colors.getOrElse(damage) { "white" } + "_terracotta"
        "fish" -> listOf("cod", "salmon", "tropical_fish", "pufferfish").getOrElse(damage) { "cod" }
        "cooked_fish" -> if (damage == 1) "cooked_salmon" else "cooked_cod"
        "web" -> "cobweb"
        "reeds" -> "sugar_cane"
        "fireworks" -> "firework_rocket"
        "firework_charge" -> "firework_star"
        "speckled_melon" -> "glistering_melon_slice"
        "melon" -> "melon_slice"
        "melon_block" -> "melon"
        "lit_pumpkin" -> "jack_o_lantern"
        "netherbrick" -> "nether_brick"
        "trapdoor" -> "oak_trapdoor"
        "boat" -> "oak_boat"
        "bed" -> "red_bed"
        "red_flower" -> "poppy"
        "yellow_flower" -> "dandelion"
        "sapling" -> "oak_sapling"
        "log" -> "oak_log"
        "planks" -> "oak_planks"
        "leaves" -> "oak_leaves"
        "golden_rail" -> "powered_rail"
        "spawn_egg", "monster_egg" -> "egg"
        "enchanted_book" -> "enchanted_book"
        else -> legacy
    }
}
