package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.SeaCreatureConfig
import dev.ice.data.SeaCreature
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import net.minecraft.ChatFormatting
import net.minecraft.network.chat.Component

/**
 * Fishing -> Rare Drops (drops and messages from Feesh, github.com/sleepy-panda/feesh, Apache-2.0):
 *  - your drop: "RARE DROP! Radioactive Vial (+178✯ Magic Find)", "RARE DROP! Enchanted Book (Flash I)",
 *    "PET DROP! Baby Yeti", "GREAT / OUTSTANDING CATCH! You caught a [Lvl 1] Squid!" (pet rarity by its color),
 *    "Wow! <you> found a Phoenix pet!", "WOW! <you> found an Aquamarine Dye #95!", "SUPER WOW! <you> lootshared ...";
 *  - alert: title (+ your name / the party member under it) for the chosen drops; party members' drops from their
 *    Feesh / ICE message "--> A Deep Sea Orb has dropped <--" (with a sound - SkyBlock already plays one for yours);
 *  - share: "--> A RADIOACTIVE VIAL has dropped <--"-like Feesh message to party chat;
 *  - stats: fishing time and sea creatures caught since the last drop of the same item (and of its sea creature,
 *    for the drops of one creature).
 */
object RareDrops : Listener {
    private val config: SeaCreatureConfig get() = Config.data.fishing.seaCreatures

    /** [source]: the only sea creature it drops from (its catches are counted too), null = several / treasure. */
    class Drop(val name: String, val color: String, val extremelyRare: Boolean, val source: String? = null, val alternate: List<String> = emptyList()) {
        val displayName get() = color + name
        fun title(): String {
            val base = color + "§l" + name.substringBefore(" (")
            return if (extremelyRare) "§6§kx§r $base §6§kx" else base
        }
    }

    val all: List<Drop> = listOf(
        Drop("Lucky Clover Core", "§5", false),
        Drop("Deep Sea Orb", "§5", false),
        Drop("Radioactive Vial", "§d", true, "Lord Jawbus"),
        Drop("Magma Core", "§9", false),
        Drop("Tiki Mask", "§6", true, "Wiki Tiki"),
        Drop("Titanoboa Shed", "§6", true, "Titanoboa"),
        Drop("Snake Eyes", "§6", true, "Titanoboa"),
        Drop("Octopus Tendril", "§6", false, "Blue Ringed Octopus"),
        Drop("Troubled Bubble", "§6", false),
        Drop("Scuttler Shell", "§d", false, "Fiery Scuttler"),
        Drop("Burnt Texts", "§6", true),
        Drop("Flash 1", "§d", false, alternate = listOf("Flash I")),
        Drop("Pyroclasm 6", "§9", false, alternate = listOf("Pyroclasm VI")),
        Drop("Piscary 6", "§9", false, alternate = listOf("Piscary VI")),
        Drop("Vibrant Coral", "§6", false),
        Drop("True Ice", "§6", false, alternate = listOf("Hilt of True Ice")),
        Drop("Prince's Crown Jewel", "§6", true, "Frog Prince"),
        Drop("Distant Echo", "§6", false),
        Drop("Reinforced Netting", "§6", false),
        Drop("Water Hyacinth", "§6", false),
        Drop("Severed Pincer", "§6", false),
        Drop("Chain of the End Times", "§6", false),
        Drop("Brimstone Handle", "§5", false),
        Drop("Mound of Seagrass", "§5", false),
        Drop("Isopod Husk", "§5", false, "Giant Isopod"),
        Drop("Baby Yeti (Common)", "§f", false, "Yeti"),
        Drop("Megalodon (Legendary)", "§6", false, "Great White Shark"),
        Drop("Megalodon (Epic)", "§5", false, "Great White Shark"),
        Drop("Flying Fish (Legendary)", "§6", false),
        Drop("Squid (Legendary)", "§6", false),
        Drop("Squid (Epic)", "§5", false),
        Drop("Squid (Rare)", "§9", false),
        Drop("Squid (Uncommon)", "§a", false),
        Drop("Squid (Common)", "§f", false),
        Drop("Phoenix", "§c", true),
        Drop("Carmine Dye", "§4", true),
        Drop("Aquamarine Dye", "§b", true),
        Drop("Iceberg Dye", "§3", true),
        Drop("Midnight Dye", "§5", true),
        Drop("Treasure Dye", "§6", true),
        Drop("Periwinkle Dye", "§3", true),
        Drop("Bone Dye", "§f", true),
    )

    private val byName: Map<String, Drop> = buildMap {
        for (d in all) {
            put(d.name.lowercase(), d)
            d.alternate.forEach { put(it.lowercase(), d) }
        }
    }

    fun find(name: String): Drop? = byName[name.trim().lowercase()]

    /** Is [drop] on in [list] (missing = on). */
    fun selected(list: Map<String, Boolean>, drop: Drop) = list[drop.name] ?: true

    // ---------------- Your drops ----------------

    private val rareDrop = Regex("^RARE DROP! (?:Enchanted Book \\((?<book>.+?)\\)|(?<item>.+?))(?: \\(\\+[\\d,]+\\S* Magic Find\\))?$")
    private val petDrop = Regex("^PET DROP! (?:(?:LEGENDARY|EPIC|RARE|UNCOMMON|COMMON) )?(?<pet>.+?)(?: \\(\\+[\\d,]+\\S* Magic Find\\))?$")
    private val petCatch = Regex("^\\S* ?(?:GREAT|OUTSTANDING) CATCH! You caught an? \\[Lvl 1] (?:(?:LEGENDARY|EPIC|RARE|UNCOMMON|COMMON) )?(?<pet>.+?)!$")
    private val phoenix = Regex("^Wow! (?<player>.+?) found a Phoenix pet!.*$")
    private val dye = Regex("^WOW! (?<player>.+?) found an? (?<dye>.+? Dye)(?: #\\d+)?!.*$")
    private val dyeShare = Regex("^SUPER WOW! (?<player>.+?) lootshared(?: an?)? (?<dye>.+? Dye)(?: #\\d+)?!$")

    /** GAME messages (with their colors, for the pet rarity). */
    fun onChatComponent(message: Component) {
        if (!config.dropAlert && !config.dropShare && !config.dropStats) return
        val text = SkyBlockData.stripColor(message.string).trim()
        if (text.isEmpty()) return
        val me = ownName()
        val drop: Drop? = run {
            rareDrop.matchEntire(text)?.let { m -> return@run find(m.groups["book"]?.value ?: m.groups["item"]!!.value) }
            (petDrop.matchEntire(text) ?: petCatch.matchEntire(text))?.let { m ->
                val pet = m.groups["pet"]!!.value
                val rarity = rarityOf(colorOf(message, pet)) ?: return@run null
                return@run find("$pet ($rarity)")
            }
            phoenix.matchEntire(text)?.let { m -> return@run if (isMe(m.groups["player"]!!.value, me)) find("Phoenix") else null }
            (dye.matchEntire(text) ?: dyeShare.matchEntire(text))?.let { m ->
                return@run if (isMe(m.groups["player"]!!.value, me)) find(m.groups["dye"]!!.value) else null
            }
            null
        }
        if (drop != null) onDrop(drop)
    }

    private fun isMe(playerAndRank: String, me: String) = me.isNotEmpty() && playerAndRank.split(' ').lastOrNull() == me

    private fun onDrop(drop: Drop) {
        if (config.dropAlert && selected(config.dropAlertList, drop)) {
            TitleOverlay.show(drop.title(), 3_000, "§7" + ownName())
        }
        if (config.dropShare && selected(config.dropShareList, drop)) {
            // Feesh format (pets with the rarity: "Baby Yeti (Common)")
            Meow.bySelf { mc.player?.connection?.sendCommand("pc --> ${dev.ice.data.SeaCreatures.article(drop.name)} ${drop.name} has dropped <--") }
        }
        if (config.dropStats && selected(config.dropAlertList, drop)) {
            val p = config.dropProgress.remove(drop.name)
            if (p != null) {
                val source = drop.source?.let { s -> ", ${dev.ice.data.SeaCreatures.byName(s)?.color ?: "§f"}$s§7: §f${p.source}" }.orEmpty()
                Chat.send("${drop.color}§l${drop.name.substringBefore(" (")} §7took §f${SeaCreatureFeatures.formatTime(p.millis)} §7and §f${p.creatures} §7sea creatures$source")
            }
            Config.save()
        }
    }

    /** From [SeaCreatureFeatures] on each of your catches: [gap] = fishing time since the last catch. */
    fun onSeaCreature(sc: SeaCreature, dh: Boolean, gap: Long) {
        if (!config.dropStats) return
        val count = if (dh) 2 else 1
        for (drop in all) {
            if (!selected(config.dropAlertList, drop)) continue
            val p = config.dropProgress.getOrPut(drop.name) { dev.ice.config.DropProgress() }
            p.creatures += count
            p.millis += gap
            if (drop.source == sc.name) p.source += count
        }
    }

    // ---------------- Party members' drops ----------------

    private val partyLine = Regex("^\\p{L}+ > (?:\\[[^]]+] )?(?<player>[A-Za-z0-9_]{1,16}): (?<msg>.+)$")
    private val feeshDrop = Regex("^--> (?:A|An) (?<item>.+?) has dropped(?: \\([^)]*\\))? <--$")

    /** Clean chat lines (from [SeaCreatureFeatures.onChat]'s listener chain). */
    override fun onChat(message: String) {
        val text = message.trim()
        if (!config.dropAcceptParty) return
        val m = partyLine.matchEntire(text) ?: return
        val player = m.groups["player"]!!.value
        if (player.equals(ownName(), ignoreCase = true)) return
        val item = feeshDrop.matchEntire(m.groups["msg"]!!.value.trim())?.groups?.get("item")?.value ?: return
        // Pets are shared without the rarity: the first of that name
        val drop = find(item) ?: all.firstOrNull { it.name.substringBefore(" (").equals(item, ignoreCase = true) } ?: return
        if (!selected(config.dropAcceptPartyList, drop)) return
        TitleOverlay.show(drop.title(), 3_000, "§7$player")
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.RARE_DROP)
    }

    // ---------------- Helpers ----------------

    private fun ownName() = mc.player?.gameProfile?.name() ?: ""

    /** The color code of the part of [message] with [text] (styled parts, or a "§x" right before it in the text). */
    fun colorOf(message: Component, text: String): String? {
        val raw = message.string
        val at = raw.indexOf(text)
        if (at >= 2) {
            val codes = Regex("§([0-9a-fA-F])").findAll(raw.substring(0, at)).lastOrNull()
            if (codes != null) return "§" + codes.groupValues[1].lowercase()
        }
        val parts = runCatching { message.toFlatList() }.getOrNull().orEmpty()
        val part = parts.firstOrNull { it.string.contains(text) } ?: return null
        val color = part.style.color ?: return null
        // Named colors serialize as their name ("gold"), like ChatFormatting
        return ChatFormatting.entries.firstOrNull { it.name.lowercase() == color.serialize() }?.toString()?.take(2)
    }

    private fun rarityOf(code: String?) = when (code) {
        "§f" -> "Common"
        "§a" -> "Uncommon"
        "§9" -> "Rare"
        "§5" -> "Epic"
        "§6" -> "Legendary"
        "§d" -> "Mythic"
        else -> null
    }
}
