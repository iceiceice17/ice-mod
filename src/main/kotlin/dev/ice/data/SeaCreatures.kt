package dev.ice.data

/**
 * Sea creatures: name, rarity color, the chat message of your catch, rare (Feesh default selection),
 * can be double hooked. From Feesh (github.com/sleepy-panda/feesh, Apache-2.0) constants/SeaCreatures.kt.
 */
data class SeaCreature(val name: String, val color: String, val message: String, val doubleHookable: Boolean = true) {
    val displayName get() = color + name
}

object SeaCreatures {
    val all = listOf(
        // 0.28: MYTHIC in the Hub Sea Creature pool
        SeaCreature("Water Hydra", "§d", "The Water Hydra has come to test your strength.", true),
        SeaCreature("Carrot King", "§9", "Is this even a fish? It's the Carrot King!", true),
        SeaCreature("Squid", "§f", "A Squid appeared.", true),
        SeaCreature("Sea Walker", "§f", "You caught a Sea Walker.", true),
        SeaCreature("Sea Witch", "§a", "It looks like you've disrupted the Sea Witch's brewing session. Watch out, she's furious!", true),
        SeaCreature("Sea Archer", "§a", "You reeled in a Sea Archer.", true),
        SeaCreature("Rider of the Deep", "§a", "The Rider of the Deep has emerged.", true),
        SeaCreature("Catfish", "§9", "Huh? A Catfish!", true),
        SeaCreature("Sea Leech", "§9", "Gross! A Sea Leech!", true),
        // 0.28: Guardian Defender -> Hub Guardian (LEGENDARY, Hub Sea Creature)
        SeaCreature("Hub Guardian", "§6", "You've discovered a Hub Guardian of the sea.", true),
        // 0.28: Deep Sea Protector -> Outpost Protector (Hub Sea Creature)
        SeaCreature("Outpost Protector", "§5", "You have awoken the Outpost Protector, prepare for a battle!", true),
        SeaCreature("Agarimoo", "§9", "Your Chumcap Bucket trembles, it's an Agarimoo.", true),
        SeaCreature("Inkling", "§a", "You get an inkling that you've caught... an Inkling!", true),
        SeaCreature("Manta Ray", "§5", "A majestic creature rises from the water. It's a Manta Ray.", true),
        SeaCreature("Frog Man", "§f", "Is it a frog? Is it a man? Well, yes, sorta, IT'S FROG MAN!!!!!!", true),
        SeaCreature("Snapping Turtle", "§9", "A Snapping Turtle is coming your way, and it's ANGRY!", true),
        SeaCreature("Blue Ringed Octopus", "§6", "A garish set of tentacles arise. It's a Blue Ringed Octopus!", true),
        SeaCreature("Wiki Tiki", "§d", "The water bubbles and froths. A massive form emerges- you have disturbed the Wiki Tiki! You shall pay the price.", true),
        SeaCreature("Great White Shark", "§6", "Hide no longer, a Great White Shark has tracked your scent and thirsts for your blood!", true),
        SeaCreature("Nurse Shark", "§a", "A tiny fin emerges from the water, you've caught a Nurse Shark.", true),
        SeaCreature("Blue Shark", "§9", "You spot a fin as blue as the water it came from, it's a Blue Shark.", true),
        SeaCreature("Tiger Shark", "§5", "A striped beast bounds from the depths, the wild Tiger Shark!", true),
        SeaCreature("Reindrake", "§d", "A Reindrake forms from the depths.", true),
        SeaCreature("Yeti", "§6", "What is this creature!?", true),
        SeaCreature("Nutcracker", "§5", "You found a forgotten Nutcracker laying beneath the ice.", true),
        SeaCreature("Frozen Steve", "§f", "Frozen Steve fell into the pond long ago, never to resurface...until now!", true),
        SeaCreature("Frosty", "§a", "It's a snowman! He looks harmless.", true),
        SeaCreature("Grinch", "§9", "The Grinch stole Jerry's Gifts...get them back!", true),
        SeaCreature("Phantom Fisher", "§6", "The spirit of a long lost Phantom Fisher has come to haunt you.", true),
        SeaCreature("Grim Reaper", "§d", "This can't be! The manifestation of death himself!", true),
        SeaCreature("Scarecrow", "§a", "Phew! It's only a Scarecrow.", true),
        SeaCreature("Nightmare", "§9", "You hear trotting from beneath the waves, you caught a Nightmare.", true),
        SeaCreature("Werewolf", "§5", "It must be a full moon, a Werewolf appears.", true),
        SeaCreature("Jumpin' Jack", "§f", "Watch out! It's Jumpin' Jack.", true),
        SeaCreature("Fried Chicken", "§f", "Smells of burning. Must be a Fried Chicken.", true),
        SeaCreature("Fireproof Witch", "§9", "Trouble's brewing, it's a Fireproof Witch!", true),
        SeaCreature("Magma Slug", "§a", "From beneath the lava appears a Magma Slug.", true),
        SeaCreature("Moogma", "§a", "You hear a faint Moo from the lava... A Moogma appears.", true),
        SeaCreature("Lava Leech", "§9", "A small but fearsome Lava Leech emerges.", true),
        SeaCreature("Pyroclastic Worm", "§9", "You feel the heat radiating as a Pyroclastic Worm surfaces.", true),
        SeaCreature("Lava Flame", "§9", "A Lava Flame flies out from beneath the lava.", true),
        SeaCreature("Fire Eel", "§9", "A Fire Eel slithers out from the depths.", true),
        SeaCreature("Taurus", "§5", "Taurus and his steed emerge.", true),
        SeaCreature("Volcanic Snail", "§a", "You feel a burning sensation as you reel in a Volcanic Snail!", true),
        SeaCreature("Magma Pillar", "§5", "A Magma Pillar rises from the lava.", true),
        SeaCreature("Fiery Scuttler", "§6", "A Fiery Scuttler inconspicuously waddles up to you, friends in tow.", true),
        SeaCreature("Thunder", "§6", "You hear a massive rumble as Thunder emerges.", true),
        SeaCreature("Lord Jawbus", "§d", "You have angered a legendary creature... Lord Jawbus has arrived.", true),
        SeaCreature("Plhlegblast", "§d", "WOAH! A Plhlegblast appeared.", true),
        SeaCreature("Ragnarok", "§d", "The sky darkens and the air thickens. The end times are upon us: Ragnarok is here.", true),
        SeaCreature("Vanquisher", "§5", "A Vanquisher is spawning nearby!", false),
        SeaCreature("Oasis Rabbit", "§a", "An Oasis Rabbit appears from the water.", true),
        SeaCreature("Oasis Sheep", "§a", "An Oasis Sheep appears from the water.", true),
        SeaCreature("Abyssal Miner", "§6", "An Abyssal Miner breaks out of the water!", true),
        SeaCreature("Water Worm", "§9", "A Water Worm surfaces!", true),
        SeaCreature("Poisoned Water Worm", "§9", "A Poisoned Water Worm surfaces!", true),
        SeaCreature("Flaming Worm", "§9", "A Flaming Worm surfaces from the depths!", true),
        SeaCreature("Lava Blaze", "§5", "A Lava Blaze has surfaced from the depths!", true),
        SeaCreature("Lava Pigman", "§5", "A Lava Pigman arose from the depths!", true),
        SeaCreature("Small Mithril Grubber", "§a", "A leech of the mines surfaces... you've caught a Mithril Grubber.", true),
        SeaCreature("Medium Mithril Grubber", "§a", "A leech of the mines surfaces... you've caught a Medium Mithril Grubber.", true),
        SeaCreature("Large Mithril Grubber", "§a", "A leech of the mines surfaces... you've caught a Large Mithril Grubber.", true),
        SeaCreature("Bloated Mithril Grubber", "§a", "A leech of the mines surfaces... you've caught a Bloated Mithril Grubber.", true),
        SeaCreature("Trash Gobbler", "§f", "The Trash Gobbler is hungry for you!", true),
        SeaCreature("Dumpster Diver", "§a", "A Dumpster Diver has emerged from the swamp!", true),
        SeaCreature("Banshee", "§9", "The desolate wail of a Banshee breaks the silence.", true),
        SeaCreature("Bayou Sludge", "§5", "A swampy mass of slime emerges, the Bayou Sludge!", true),
        SeaCreature("Alligator", "§6", "A long snout breaks the surface of the water. It's an Alligator!", true),
        SeaCreature("Titanoboa", "§d", "A massive Titanoboa surfaces. Its body stretches as far as the eye can see.", true),
        SeaCreature("Nessie", "§d", "You've caused a disturbance in the loch. Could it be... Nessie?", true),
        SeaCreature("The Loch Emperor", "§6", "The Loch Emperor arises from the depths.", true),
        SeaCreature("Bogged", "§f", "You've hooked a Bogged!", true),
        SeaCreature("Tadgang", "§9", "A gang of Liltads!", true),
        SeaCreature("Ent", "§5", "You've hooked an Ent, as ancient as the forest itself.", true),
        SeaCreature("Wetwing", "§a", "Look! A Wetwing emerges!", true),
        SeaCreature("Stridersurfer", "§9", "You caught a Stridersurfer.", true),
        SeaCreature("Atoll Croaker", "§f", "An inquisitive Atoll Croaker takes the bait!", true),
        SeaCreature("Lotus Guardian", "§a", "A Lotus Guardian emerges, ready to protect the Atoll.", true),
        SeaCreature("gorF", "§9", "What even is that?! A... gorF?", true),
        SeaCreature("Drowned Captain", "§5", "A Drowned Captain takes hold of your bobber!", true),
        SeaCreature("Puddle Jumper", "§6", "A Puddle Jumper is preparing for liftoff—cast your rod into it and hold on tight!", false),
        SeaCreature("Frog Prince", "§d", "Bow down before the Frog Prince... or pay the hefty price!", true),
        SeaCreature("Haggard", "§f", "A Haggard stumbles to the shore, ready for a fight!", true),
        SeaCreature("Brineling", "§a", "A Brineling interrupts you with a stream of bubbles!", true),
        SeaCreature("Sprawl", "§9", "A Sprawl emerges from the blue, and it's looking for you!", true),
        SeaCreature("Torrid", "§5", "The laughter of a Torrid echoes through the air.", true),
        SeaCreature("Silkbreeze", "§6", "Something zips through the air - it's a Silkbreeze!", true),
        SeaCreature("Giant Isopod", "§d", "A Giant Isopod was dredged up from the depths!", true),
    )

    /** The rare ones (Feesh alerts by default): the only ones in the alert / share / HP / hide players lists. */
    val RARE = listOf(
        "Abyssal Miner", "Alligator", "Blue Ringed Octopus", "Bloated Mithril Grubber", "Carrot King", "Fiery Scuttler",
        "Frog Prince", "Giant Isopod", "Great White Shark", "Grim Reaper", "Lord Jawbus", "Nessie", "Phantom Fisher",
        "Plhlegblast", "Puddle Jumper", "Ragnarok", "Reindrake", "Silkbreeze", "The Loch Emperor", "Thunder", "Titanoboa",
        "Vanquisher", "Water Hydra", "Wiki Tiki", "Yeti",
    )

    /** Not caught themselves but have HP worth watching (Feesh HP list): name -> color. */
    val HP_EXTRA = mapOf("Jawbus Follower" to "§c", "Wiki Tiki Laser Totem" to "§c")

    /** Rare creatures, sorted by name, for the settings lists. */
    val rare: List<SeaCreature> by lazy { RARE.mapNotNull { byName(it) }.sortedBy { it.name.lowercase() } }

    private val byMessage = all.associateBy { it.message }
    private val byName = all.associateBy { it.name.lowercase() }

    fun byCatchMessage(message: String): SeaCreature? = byMessage[message]
    fun byName(name: String): SeaCreature? = byName[name.trim().lowercase()]

    /** "A" / "An" in front of the name. */
    fun article(name: String) = if (name.firstOrNull()?.lowercaseChar() in setOf('a', 'e', 'i', 'o', 'u')) "An" else "A"
}
