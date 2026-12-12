package dev.ice.features.pv

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtAccounter
import net.minecraft.nbt.NbtIo
import java.io.ByteArrayInputStream
import java.util.Base64

/** Profile viewer: one player's SkyBlock profile, read from the Hypixel /v2/skyblock/profiles answer. */
class PvProfile(
    val name: String,
    val uuid: String,
    val profileName: String,
    val gameMode: String,
    val sbLevel: Double,
    val purse: Double,
    val coopBank: Double?,
    val personalBank: Double?,
    val goldCollection: Long,
    val fairySouls: Int,
    val magicalPower: Int,
    val firstJoin: Long,
    val skills: List<Skill>,
    val slayers: List<Slayer>,
    val dungeons: Dungeons,
    val inventory: List<PvItem?>,
    val armor: List<PvItem?>,
    val equipment: List<PvItem?>,
    val enderChest: List<PvItem?>,
    val accessories: List<PvItem?>,
    /** Wardrobe: pages of 36 (4 rows x 9 sets); a set is a column. */
    val wardrobe: List<PvItem?>,
    /** Equipment wardrobe: same layout (necklace, cloak, belt, gloves). */
    val equipmentWardrobe: List<PvItem?>,
    /** Backpacks by slot (index = backpack slot, at least 18; null = no backpack there): (icon, contents). */
    val backpacks: List<Pair<PvItem?, List<PvItem?>>?>,
    val pets: List<Pet>,
    val otherProfiles: List<String>,
) {
    /** Skill average like SkyCrypt: every skill but social and runecrafting (hunting counts), capped, with progress. */
    private val avgSkills get() = skills.filter { it.key != "social" && it.key != "runecrafting" }
    val cappedSkillAverage get() = avgSkills.let { s -> if (s.isEmpty()) 0.0 else s.sumOf { it.raw.coerceAtMost(it.cap.toDouble()) } / s.size }

    class Level(val level: Double, val xp: Double, val max: Int) {
        val whole get() = level.toInt()
        val progress get() = level - level.toInt()
        val maxed get() = whole >= max
    }

    /** [raw]: level without the cap (overflow like HateCheaters / Soopy), [cap]: max level. */
    class Skill(val name: String, val level: Level, val raw: Double = level.level, val cap: Int = level.max, val key: String = name.lowercase(), val xp: Double = level.xp)
    class Slayer(val name: String, val xp: Long, val level: Int, val kills: List<Int>, val key: String = "", val progressLevel: Double = level.toDouble(), val cap: Int = 9)
    class DClass(val name: String, val level: Level, val selected: Boolean)
    class Floor(val name: String, val completions: Int, val fastestSPlus: Long?, val fastestS: Long?, val fastest: Long? = null)
    class Dungeons(val catacombs: Level, val classes: List<DClass>, val secrets: Long, val floors: List<Floor>, val masterFloors: List<Floor>, val bloodMobKills: Long = 0, val spiritPet: Boolean = false) {
        val classAverage get() = if (classes.isEmpty()) 0.0 else classes.sumOf { it.level.level } / classes.size
        val totalRuns get() = floors.sumOf { it.completions } + masterFloors.sumOf { it.completions }
        val secretsPerRun get() = if (totalRuns == 0) 0.0 else secrets.toDouble() / totalRuns
    }
    class Pet(val type: String, val tier: String, val level: Int, val xp: Double, val active: Boolean, val heldItem: String?, val skin: String?, val maxLevel: Int = 100) {
        val maxed get() = level >= maxLevel
    }
}

/** An item from the profile (1.8 NBT): SkyBlock id, name and lore with § codes, amount, leather dye, glint. */
class PvItem(
    val id: String, val name: String, val lore: List<String>, val count: Int, val color: Int? = null, val glint: Boolean = false,
    /** The vanilla item: 1.8 numeric id + damage, head skin (base64 textures) — for items without a SkyBlock icon. */
    val legacyId: Int = 0, val damage: Int = 0, val skull: String? = null,
    /** Has a skin (helmet / pet skin): its own head texture then shows the skin, NEU's icon wouldn't. */
    val skinned: Boolean = false,
    /** Hypixel dye on it (DYE_...). */
    val dye: String? = null,
    /** Icon to use when NEU doesn't know [id] (a pet skin -> the pet itself). */
    val altId: String? = null,
)

object PvParser {
    // ---------------- leveling tables (from the NEU repo, bundled) ----------------

    private val tables: JsonObject by lazy {
        PvParser::class.java.getResourceAsStream("/assets/ice/pv/leveling.json")!!.use { JsonParser.parseReader(it.reader()).asJsonObject }
    }

    private fun table(name: String): List<Double> = tables.getAsJsonArray(name).map { it.asDouble }
    private val skillXp by lazy { table("leveling_xp") }
    private val runecraftingXp by lazy { table("runecrafting_xp") }
    private val socialXp by lazy { table("social") }
    private val catacombsXp by lazy { table("catacombs") }
    private val petLevels by lazy { table("pet_levels") }
    private val caps by lazy { tables.getAsJsonObject("leveling_caps") }

    /** Level from total xp with a per-level table; past the table end (catacombs 50+) 200M per level. */
    fun level(xp: Double, perLevel: List<Double>, cap: Int, overflowPerLevel: Double = 0.0): PvProfile.Level {
        var remaining = xp
        var level = 0
        for (need in perLevel) {
            if (level >= cap) break
            if (remaining < need) return PvProfile.Level(level + remaining / need, xp, cap)
            remaining -= need
            level++
        }
        if (overflowPerLevel > 0 && level >= perLevel.size) return PvProfile.Level(level + remaining / overflowPerLevel, xp, cap)
        return PvProfile.Level(level.toDouble(), xp, cap)
    }

    private fun cap(skill: String) = when (skill) {
        "taming", "mining", "enchanting", "farming", "combat" -> 60
        "foraging" -> 54
        "carpentry", "fishing", "alchemy" -> 50
        "runecrafting", "social" -> 25
        else -> caps.get(skill)?.asInt ?: 50
    }

    /** Level with progress and overflow past the table (HateCheaters / SoopyV2 formula). */
    fun levelWithProgress(experience: Double, values: List<Double>, slope: Double = 0.0): Double {
        var xp = experience
        var level = 0
        val max = values.lastOrNull() ?: return 0.0
        for (need in values) {
            if (xp < need) return level + xp / need
            xp -= need
            level++
        }
        if (slope <= 0) return level + (xp / max).toInt() + (xp % max) / max
        var reqSlope = slope
        var required = max + reqSlope
        while (xp > required) {
            level++
            xp -= required
            required += reqSlope
            if (level % 10 == 0) reqSlope *= 2
        }
        return level + xp / required
    }

    /** Catacombs / class level without the cap of 50: every level past 50 is 200M xp (like Odin / HateCheaters). */
    private fun dungeonLevel(xp: Double): PvProfile.Level {
        val table = catacombsXp.take(50)
        val total = table.sum()
        val level = if (xp < total) levelWithProgress(xp, table) else 50 + (xp - total) / 200_000_000.0
        return PvProfile.Level(level, xp, 50)
    }

    private val slayerLevels = listOf(5.0, 10.0, 185.0, 800.0, 4000.0, 15000.0, 80000.0, 300000.0, 600000.0)
    private val vampireLevels = listOf(20.0, 55.0, 165.0, 600.0, 1560.0)

    // ---------------- json helpers ----------------

    private fun JsonObject.obj(vararg path: String): JsonObject? {
        var cur: JsonObject = this
        for (p in path) cur = cur.get(p)?.takeIf { it.isJsonObject }?.asJsonObject ?: return null
        return cur
    }

    private fun JsonObject.num(vararg path: String): Double? {
        val parent = if (path.size == 1) this else obj(*path.dropLast(1).toTypedArray()) ?: return null
        return parent.get(path.last())?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asDouble
    }

    private fun JsonObject.str(vararg path: String): String? {
        val parent = if (path.size == 1) this else obj(*path.dropLast(1).toTypedArray()) ?: return null
        return parent.get(path.last())?.takeIf { it.isJsonPrimitive }?.asString
    }

    // ---------------- items ----------------

    /** Base64 + gzip NBT {i: [items]} from the API. */
    fun items(data: String?): List<PvItem?> {
        if (data.isNullOrBlank()) return emptyList()
        return runCatching {
            // MIME decoder: tolerant to line breaks / missing padding in the API's base64
            val tag = NbtIo.readCompressed(ByteArrayInputStream(Base64.getMimeDecoder().decode(data)), NbtAccounter.unlimitedHeap())
            val list = tag.getListOrEmpty("i")
            // One broken item must not lose the whole inventory
            (0 until list.size).map { i -> runCatching { item(list.getCompoundOrEmpty(i)) }.getOrNull() }
        }.onFailure { org.slf4j.LoggerFactory.getLogger("ICE PV").warn("[ICE PV] could not read items", it) }.getOrDefault(emptyList())
    }

    private fun item(c: CompoundTag): PvItem? {
        if (c.isEmpty) return null
        val tag = c.getCompoundOrEmpty("tag")
        val display = tag.getCompoundOrEmpty("display")
        val extra = tag.getCompoundOrEmpty("ExtraAttributes")
        val loreTag = display.getListOrEmpty("Lore")
        val lore = (0 until loreTag.size).map { loreTag.getStringOr(it, "") }
        var id = extra.getStringOr("id", "")
        var skinned = extra.getStringOr("skin", "").isNotEmpty()
        // Pets in the inventory: PET + petInfo
        if (id == "PET") {
            runCatching {
                val info = JsonParser.parseString(extra.getStringOr("petInfo", "{}")).asJsonObject
                id = "${info.get("type").asString};${tierIndex(info.get("tier").asString)}"
                if (info.get("skin")?.takeIf { it.isJsonPrimitive }?.asString?.isNotEmpty() == true) skinned = true
            }
        }
        // NEU ids of books and runes: "ULTIMATE_WISE;5", "SPIRIT_RUNE;3"
        if (id == "ENCHANTED_BOOK") {
            val ench = extra.getCompoundOrEmpty("enchantments")
            ench.keySet().singleOrNull()?.let { k -> id = "${k.uppercase()};${ench.getIntOr(k, 1)}" }
        } else if (id == "RUNE" || id == "UNIQUE_RUNE") {
            val runes = extra.getCompoundOrEmpty("runes")
            runes.keySet().firstOrNull()?.let { k -> id = "${k.uppercase()}_RUNE;${runes.getIntOr(k, 1)}" }
        }
        val name = display.getStringOr("Name", id)
        val color = display.getIntOr("color", -1).takeIf { it >= 0 }
        val glint = tag.getListOrEmpty("ench").size > 0 || !extra.getCompoundOrEmpty("enchantments").isEmpty
        val textures = tag.getCompoundOrEmpty("SkullOwner").getCompoundOrEmpty("Properties").getListOrEmpty("textures")
        val skull = if (textures.size > 0) textures.getCompoundOrEmpty(0).getStringOr("Value", "").takeIf { it.isNotEmpty() } else null
        return PvItem(
            id, name, lore, c.getByteOr("Count", 1.toByte()).toInt().coerceAtLeast(1), color, glint,
            c.getIntOr("id", 0), c.getIntOr("Damage", 0), skull,
            skinned, extra.getStringOr("dye_item", "").takeIf { it.isNotEmpty() },
        )
    }

    /** NEU's tier numbers: ...MYTHIC = 5, DIVINE = 6, SPECIAL = 7, VERY_SPECIAL = 8. */
    private val tiers = listOf("COMMON", "UNCOMMON", "RARE", "EPIC", "LEGENDARY", "MYTHIC", "DIVINE", "SPECIAL", "VERY_SPECIAL")
    fun tierIndex(tier: String) = tiers.indexOf(tier).coerceAtLeast(0)

    // ---------------- profile ----------------

    private fun petLevel(type: String, tier: String, xp: Double): Int {
        val custom = tables.getAsJsonObject("custom_pet_leveling")?.get(type)?.asJsonObject
        val maxLevel = custom?.get("max_level")?.asInt ?: 100
        val offset = tables.getAsJsonObject("pet_rarity_offset").get(tier)?.asInt ?: 0
        val levels = petLevels.drop(offset).take(maxLevel - 1) +
            (custom?.getAsJsonArray("pet_levels")?.map { it.asDouble } ?: emptyList())
        var remaining = xp
        var level = 1
        for (need in levels) {
            if (level >= maxLevel || remaining < need) break
            remaining -= need
            level++
        }
        return level
    }

    private val slayerNames = linkedMapOf(
        "zombie" to "Revenant", "spider" to "Tarantula", "wolf" to "Sven", "enderman" to "Voidgloom", "blaze" to "Inferno", "vampire" to "Riftstalker",
    )

    private val skillNames = listOf(
        "farming", "mining", "combat", "foraging", "fishing", "enchanting", "alchemy", "taming", "carpentry", "hunting", "runecrafting", "social",
    )

    private fun floors(type: JsonObject?, master: Boolean): List<PvProfile.Floor> {
        val range = if (master) 1..7 else 0..7
        return range.map { f ->
            val key = f.toString()
            PvProfile.Floor(
                if (f == 0) "Entrance" else if (master) "M$f" else "F$f",
                type?.obj("tier_completions")?.num(key)?.toInt() ?: 0,
                type?.obj("fastest_time_s_plus")?.num(key)?.toLong(),
                type?.obj("fastest_time_s")?.num(key)?.toLong(),
                type?.obj("fastest_time")?.num(key)?.toLong(),
            )
        }
    }

    /**
     * The new wardrobe (member.loadout.armor / .equipment: "1".."27" -> {HELMET: {data}, ...}, equipped_set) in the
     * old layout: pages of 9 sets, a row per piece. The worn set is empty there, its pieces are the worn ones.
     */
    private fun loadouts(root: JsonObject?, pieces: List<String>, worn: List<PvItem?>): List<PvItem?>? {
        root ?: return null
        val sets = root.keySet().mapNotNull { it.toIntOrNull() }.filter { it > 0 }
        if (sets.isEmpty()) return null
        val count = sets.max()
        val equipped = root.num("equipped_set")?.toInt()
        val pages = (count + 8) / 9
        val result = MutableList<PvItem?>(pages * 36) { null }
        for (set in 1..count) {
            val o = root.obj(set.toString())
            val page = (set - 1) / 9
            val column = (set - 1) % 9
            pieces.forEachIndexed { row, piece ->
                val item = if (set == equipped) worn.getOrNull(row) else items(o?.obj(piece)?.str("data")).firstOrNull()
                result[page * 36 + row * 9 + column] = item
            }
        }
        return result
    }

    /** [root] = the whole /profiles answer; [uuid] without dashes. */
    fun parse(root: JsonObject, uuid: String, name: String, profileName: String? = null): PvProfile? {
        val profiles = root.getAsJsonArray("profiles") ?: return null
        val all = profiles.mapNotNull { it.takeIf(JsonElement::isJsonObject)?.asJsonObject }
        val profile = (profileName?.let { n -> all.firstOrNull { it.str("cute_name").equals(n, true) } }
            ?: all.firstOrNull { it.get("selected")?.asBoolean == true } ?: all.firstOrNull()) ?: return null
        val member = profile.obj("members", uuid) ?: return null

        val experience = member.obj("player_data", "experience")
        val skills = skillNames.map { skill ->
            val xp = experience?.num("SKILL_${skill.uppercase()}") ?: 0.0
            val lvl = when (skill) {
                "runecrafting" -> level(xp, runecraftingXp, 25)
                "social" -> level(xp, socialXp, 25)
                "farming" -> level(xp, skillXp, 50 + (member.num("jacobs_contest", "perks", "farming_level_cap")?.toInt() ?: 0))
                else -> level(xp, skillXp, cap(skill))
            }
            val table = when (skill) { "runecrafting" -> runecraftingXp; "social" -> socialXp; else -> skillXp }
            val raw = levelWithProgress(xp, table, if (skill == "runecrafting" || skill == "social") 0.0 else 600000.0)
            PvProfile.Skill(skill.replaceFirstChar { it.uppercase() }, lvl, raw, cap(skill), skill, xp)
        }

        val slayerXpTable = tables.getAsJsonObject("slayer_xp")
        val slayers = slayerNames.map { (key, display) ->
            val boss = member.obj("slayer", "slayer_bosses", key)
            val xp = boss?.num("xp")?.toLong() ?: 0L
            val thresholds = slayerXpTable.getAsJsonArray(key)?.map { it.asLong } ?: emptyList()
            val lvl = thresholds.count { xp >= it }
            val kills = (0..4).map { t -> boss?.num("boss_kills_tier_$t")?.toInt() ?: 0 }
            val slayerCap = if (key == "vampire") 5 else 9
            val progress = levelWithProgress(xp.toDouble(), if (key == "vampire") vampireLevels else slayerLevels).coerceAtMost(slayerCap.toDouble())
            PvProfile.Slayer(display, xp, lvl, kills, key, progress, slayerCap)
        }

        val dungeonsJson = member.obj("dungeons")
        val cataXp = dungeonsJson?.num("dungeon_types", "catacombs", "experience") ?: 0.0
        val selectedClass = dungeonsJson?.str("selected_dungeon_class")
        val classes = listOf("healer", "mage", "berserk", "archer", "tank").map { c ->
            PvProfile.DClass(
                c.replaceFirstChar { it.uppercase() },
                dungeonLevel(dungeonsJson?.num("player_classes", c, "experience") ?: 0.0),
                c == selectedClass,
            )
        }
        val dungeons = PvProfile.Dungeons(
            dungeonLevel(cataXp),
            classes,
            dungeonsJson?.num("secrets")?.toLong() ?: 0L,
            floors(dungeonsJson?.obj("dungeon_types", "catacombs"), false),
            floors(dungeonsJson?.obj("dungeon_types", "master_catacombs"), true),
            ((member.num("player_stats", "kills", "watcher_summon_undead") ?: 0.0) + (member.num("player_stats", "kills", "master_watcher_summon_undead") ?: 0.0)).toLong(),
            (member.obj("pets_data")?.getAsJsonArray("pets") ?: JsonArray()).any { e ->
                e.isJsonObject && e.asJsonObject.str("type") == "SPIRIT" && e.asJsonObject.str("tier") == "LEGENDARY"
            },
        )

        val inv = member.obj("inventory")
        val pets = (member.obj("pets_data")?.getAsJsonArray("pets") ?: JsonArray()).mapNotNull { e ->
            val p = e.takeIf { it.isJsonObject }?.asJsonObject ?: return@mapNotNull null
            val type = p.str("type") ?: return@mapNotNull null
            val tier = p.str("tier") ?: "COMMON"
            val xp = p.num("exp") ?: 0.0
            PvProfile.Pet(type, tier, petLevel(type, tier, xp), xp, p.get("active")?.asBoolean == true, p.str("heldItem"), p.str("skin"),
                tables.getAsJsonObject("custom_pet_leveling")?.get(type)?.asJsonObject?.get("max_level")?.asInt ?: 100)
        }.sortedWith(compareByDescending<PvProfile.Pet> { it.active }.thenByDescending { tierIndex(it.tier) }.thenByDescending { it.level })

        return PvProfile(
            name = name,
            uuid = uuid,
            profileName = profile.str("cute_name") ?: "?",
            gameMode = profile.str("game_mode") ?: "",
            sbLevel = (member.num("leveling", "experience") ?: 0.0) / 100.0,
            purse = member.num("currencies", "coin_purse") ?: 0.0,
            coopBank = profile.num("banking", "balance"),
            personalBank = member.num("profile", "bank_account"),
            goldCollection = member.num("collection", "GOLD_INGOT")?.toLong() ?: 0L,
            fairySouls = member.num("fairy_soul", "total_collected")?.toInt() ?: 0,
            magicalPower = member.num("accessory_bag_storage", "highest_magical_power")?.toInt() ?: 0,
            firstJoin = member.num("profile", "first_join")?.toLong() ?: 0L,
            skills = skills,
            slayers = slayers,
            dungeons = dungeons,
            inventory = items(inv?.obj("inv_contents")?.str("data")),
            armor = items(inv?.obj("inv_armor")?.str("data")).reversed(),
            equipment = items(inv?.obj("equipment_contents")?.str("data")),
            enderChest = items(inv?.obj("ender_chest_contents")?.str("data")),
            accessories = items(inv?.obj("bag_contents", "talisman_bag")?.str("data")),
            wardrobe = loadouts(member.obj("loadout", "armor"), listOf("HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS"), items(inv?.obj("inv_armor")?.str("data")).reversed())
                ?: items(inv?.obj("wardrobe_contents")?.str("data")),
            equipmentWardrobe = loadouts(member.obj("loadout", "equipment"), (1..4).map { "EQUIPMENT_SLOT_$it" }, items(inv?.obj("equipment_contents")?.str("data")))
                ?: emptyList(),
            backpacks = run {
                val contents = inv?.obj("backpack_contents")
                val icons = inv?.obj("backpack_icons")
                val slots = (contents?.keySet() ?: emptySet()).mapNotNull { it.toIntOrNull() }.filter { it >= 0 }.toSet()
                if (slots.isEmpty()) emptyList()
                else (0 until maxOf(18, slots.max() + 1)).map { slot ->
                    if (slot !in slots) null
                    else items(icons?.obj(slot.toString())?.str("data")).firstOrNull() to items(contents?.obj(slot.toString())?.str("data"))
                }
            },
            pets = pets,
            otherProfiles = all.mapNotNull { it.str("cute_name") },
        )
    }
}
