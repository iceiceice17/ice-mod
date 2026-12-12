package dev.ice.utils

import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.item.ItemStack

/** Vanilla item icons for SkyBlock item / pest names (only for display in the /profit menu). */
object ItemIcons {
    /** Checked in order: first match wins (longer names first). */
    private val nameToItem = listOf(
        // Slayer drops (vanilla look-alikes of the SkyBlock items)
        "matcha dye" to "lime_dye",
        "brick red dye" to "red_dye",
        "celeste dye" to "light_blue_dye",
        "byzantium dye" to "purple_dye",
        "flame dye" to "orange_dye",
        "sangria dye" to "red_dye",
        " dye" to "white_dye",
        "revenant viscera" to "cooked_porkchop",
        "revenant flesh" to "rotten_flesh",
        "foul flesh" to "charcoal",
        "catalyst" to "end_crystal",
        "rune" to "firework_star",
        "beheaded horror" to "zombie_head",
        "ghoul" to "zombie_head",
        "scythe blade" to "diamond_sword",
        "severed hand" to "rotten_flesh",
        "warden heart" to "heart_of_the_sea",
        "golden powder" to "glowstone_dust",
        "tarantula web" to "cobweb",
        "toxic arrow poison" to "lime_dye",
        "twilight arrow poison" to "purple_dye",
        "fly swatter" to "golden_shovel",
        "tarantula talisman" to "spider_eye",
        "vial of venom" to "fermented_spider_eye",
        "primordial eye" to "spider_eye",
        "digested mosquito" to "rotten_flesh",
        "wolf tooth" to "ghast_tear",
        "hamster wheel" to "oak_trapdoor",
        "grizzly bait" to "cod",
        "red claw egg" to "egg",
        "overflux capacitor" to "quartz",
        "furball" to "white_wool",
        "null sphere" to "firework_star",
        "null atom" to "ender_pearl",
        "null ovoid" to "ender_pearl",
        "summoning eye" to "ender_eye",
        "etherwarp merger" to "ender_eye",
        "transmission tuner" to "comparator",
        "pocket espresso machine" to "brewing_stand",
        "blood chalice" to "potion",
        "dice" to "bone_block",
        "judgement core" to "heart_of_the_sea",
        "end stone idol" to "end_stone",
        "raw soulflow" to "lapis_lazuli",
        "hazmat enderman" to "ender_pearl",
        "enderman skin" to "ender_pearl",
        "artifact upgrade" to "nether_star",
        "derelict ashe" to "gunpowder",
        "blaze powder" to "blaze_powder",
        "blaze rod" to "blaze_rod",
        "magma cream" to "magma_cream",
        "glowstone" to "glowstone_dust",
        "distillate" to "potion",
        "inverter" to "ice",
        "scorched books" to "book",
        "mana disintegrator" to "amethyst_shard",
        "power crystal" to "end_crystal",
        "magma arrows" to "arrow",
        "ice-flavored water" to "potion",
        "engineering plans" to "paper",
        "covenant seal" to "nether_brick",
        "coven seal" to "nether_brick",
        "chocolate chip" to "cocoa_beans",
        "burger" to "bread",
        "lucky block" to "gold_block",
        "dentist relic" to "quartz",
        "book bundle" to "bundle",
        "vampire part" to "bone",
        "bubba blister" to "slime_ball",
        "corpse key" to "tripwire_hook",
        "skeleton key" to "tripwire_hook",
        "tungsten key" to "tripwire_hook",
        "umber key" to "tripwire_hook",
        "gemstone" to "amethyst_shard",
        "glacite" to "packed_ice",
        "tungsten" to "clay_ball",
        "umber" to "brick",
        "mithril" to "prismarine_crystals",
        "titanium" to "iron_nugget",
        "sludge juice" to "honey_bottle",
        "bejeweled collar" to "lead",
        "shattered locket" to "heart_of_the_sea",
        "mining exp boost" to "experience_bottle",
        "brown mushroom block" to "brown_mushroom_block",
        "red mushroom block" to "red_mushroom_block",
        "mutant nether wart" to "nether_wart_block",
        "nether wart" to "nether_wart",
        "brown mushroom" to "brown_mushroom",
        "red mushroom" to "red_mushroom",
        "mushroom" to "red_mushroom",
        "golden carrot" to "golden_carrot",
        "carrot" to "carrot",
        "baked potato" to "baked_potato",
        "potato" to "potato",
        "hay bale" to "hay_block",
        "seeds" to "wheat_seeds",
        "wheat" to "wheat",
        "sugar cane" to "sugar_cane",
        "sugar" to "sugar",
        "cactus green" to "green_dye",
        "cactus" to "cactus",
        "melon block" to "melon",
        "melon" to "melon_slice",
        "pumpkin" to "pumpkin",
        "cocoa" to "cocoa_beans",
        "cookie" to "cookie",
        "sunflower" to "sunflower",
        "moonflower" to "blue_orchid",
        "rose" to "rose_bush",
        "vinyl" to "music_disc_cat",
        "slug" to "slime_ball",
        "dung" to "brown_dye",
        "honey" to "honey_bottle",
        "compost" to "bone_meal",
        "plant matter" to "kelp",
        "cheese" to "yellow_wool",
        "jelly" to "slime_block",
        "moondew" to "glass_bottle",
        "overclocker" to "repeater",
        "pesterminator" to "enchanted_book",
        "sunset" to "enchanted_book",
        "shard" to "prismarine_shard",
        "bits" to "diamond",
    )

    /** Pest -> its crop (SkyHanni PestType.crop). */
    private val pestToItem = mapOf(
        "beetle" to "nether_wart", "cricket" to "carrot", "earthworm" to "melon_slice", "field mouse" to "wheat_seeds",
        "fly" to "wheat", "locust" to "potato", "lunar moth" to "sunflower", "mite" to "cactus",
        "mosquito" to "sugar_cane", "moth" to "cocoa_beans", "rat" to "pumpkin", "slug" to "red_mushroom",
        "praying mantis" to "rose_bush", "firefly" to "blue_orchid", "dragonfly" to "sunflower",
    )

    private val cache = HashMap<String, ItemStack>()

    private fun stack(id: String, glint: Boolean): ItemStack = cache.getOrPut("$id/$glint") {
        val item = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath("minecraft", id))
        val stack = ItemStack(item)
        if (glint) runCatching { stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true) }
        stack
    }

    private val romanSuffix = Regex(" [IVX]+$")

    private val petName = Regex("^(?:\\[Lvl \\d+] )?(.+) \\((Common|Uncommon|Rare|Epic|Legendary|Mythic)\\)$")
    private val petTiers = listOf("common", "uncommon", "rare", "epic", "legendary", "mythic")
    /** Lines that aren't items. */
    private val notItems = setOf("enchanted books", "enchanting exp", "bits", "coins", "corpse key")

    /** SkyBlock id for the NEU icon: pets "Ghoul (Legendary)" -> GHOUL;4, the rest by name (PriceData). */
    private fun skyBlockId(name: String): String? {
        val lower = name.lowercase()
        if (lower in notItems || lower.endsWith(" coins")) return null
        petName.matchEntire(name)?.let { m ->
            val tier = petTiers.indexOf(m.groupValues[2].lowercase())
            return m.groupValues[1].uppercase().replace(' ', '_').replace("'", "") + ";" + tier
        }
        // "Wither Essence" -> ESSENCE_WITHER
        if (lower.endsWith(" essence")) return "ESSENCE_" + name.dropLast(8).trim().uppercase().replace(' ', '_')
        val id = dev.ice.data.PriceData.idForName(name)
        // Hunting shards have their own NEU ids (null until the shard list is loaded)
        if (id.startsWith("SHARD_")) return dev.ice.data.NeuItems.shardItemId(id)
        // Books all look the same: no download for them (runes "Bite Rune I" -> BITE_RUNE;1 do have their head)
        if (id.contains(';') && !lower.contains(" rune")) return null
        return id
    }

    /** The real SkyBlock icon (NEU repo, see [dev.ice.data.NeuItems]); a look-alike vanilla item until it's loaded. */
    /** Names whose real icon is known (the menu asks every frame: no regexes / lookups again). */
    private val resolved = HashMap<String, ItemStack>()
    /** SkyBlock id per name (null = no NEU icon for it), and when that was decided. */
    private val ids = HashMap<String, Pair<String?, Long>>()

    fun forItem(name: String, id: String? = null): ItemStack {
        if (id == null) resolved[name]?.let { return it }
        val skyBlockId = id ?: ids[name]?.takeIf { it.first != null || System.currentTimeMillis() - it.second < 5_000 }?.first
            ?: skyBlockId(name).also { ids[name] = it to System.currentTimeMillis() }
        if (skyBlockId != null) dev.ice.data.NeuItems.icon(skyBlockId)?.let { stack ->
            if (id == null) resolved[name] = stack
            return stack
        }
        return lookAlike(name)
    }

    /** Hypixel's resource pack changed (world change): icons are built again. */
    fun clearResolved() = resolved.clear()

    /** Always the plain vanilla look-alike (no NEU skull icons): crops in Farming Events, the Mousemat helper. */
    fun vanilla(name: String): ItemStack = lookAlike(name)

    private fun lookAlike(name: String): ItemStack {
        val lower = name.lowercase()
        if (lower == "enchanted books") return stack("enchanted_book", false)
        if (lower.contains("experience bottle")) return stack("experience_bottle", false)
        if (lower.startsWith("guardian")) return stack("prismarine_crystals", false)
        if (lower.contains("enchanting exp")) return stack("experience_bottle", false)
        // Before the level check: "Bite Rune I" is a rune, not a book; "Golden Ghoul Shard" is a shard
        if (lower.contains(" rune")) return stack("firework_star", false)
        if (lower.endsWith(" shard") || lower.endsWith(" shards")) return stack("prismarine_shard", false)
        if (romanSuffix.containsMatchIn(name) && !lower.contains("pesterminator") && !lower.contains("sunset")) {
            return stack("enchanted_book", false)
        }
        val id = nameToItem.firstOrNull { lower.contains(it.first) }?.second ?: "paper"
        return stack(id, lower.startsWith("enchanted") || lower.startsWith("mutant"))
    }

    /** Icon for a profit tracker HUD line, null when HUD icons are turned off. */
    fun hudIcon(name: String): ItemStack? = if (dev.ice.config.Config.profitTrackers.hudIcons) forItem(name) else null

    val hudCoins: ItemStack? get() = if (dev.ice.config.Config.profitTrackers.hudIcons) coins else null

    /** Coin lines (mob / pest kill coins). */
    val coins: ItemStack get() = stack("gold_nugget", false)

    fun forPest(pest: String): ItemStack = stack(pestToItem[pest.lowercase()] ?: "wheat_seeds", false)
}
