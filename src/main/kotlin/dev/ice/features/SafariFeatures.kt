package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.Position
import dev.ice.config.SafariShardsConfig
import dev.ice.data.NeuItems
import dev.ice.data.PartyTracker
import dev.ice.data.SkyBlockData
import dev.ice.utils.Chat
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Display
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.phys.AABB
import java.util.Base64
import java.util.Locale

/** Critter Safari biomes (from Wallahi): sidebar / tab area, else the nearest biome centre. */
enum class SafariBiome(val displayName: String, val color: String, val areaName: String, val centerX: Double, val centerZ: Double) {
    CAVERN("Cavern", "§6", "Cavern Biome", -72.6, 23.9),
    FOREST("Forest", "§2", "Forest Biome", -27.1, 22.8),
    HAUNTED("Haunted", "§5", "Haunted Biome", -25.5, -23.2),
    ICY("Icy", "§9", "Icy Biome", -73.3, -23.4);

    val shards: List<SafariShard> get() = SafariShard.entries.filter { it.biome == this }

    companion object {
        fun inSafari(): Boolean = SkyBlockData.stableIsland.equals("Safari", ignoreCase = true)

        fun current(): SafariBiome? {
            if (!inSafari()) return null
            for (line in SkyBlockData.scoreboardLines + SkyBlockData.tabLines) {
                val text = SkyBlockData.stripColor(line)
                entries.firstOrNull { text.contains(it.areaName, ignoreCase = true) }?.let { return it }
            }
            val p = mc.player ?: return null
            return entries.minBy { (it.centerX - p.x) * (it.centerX - p.x) + (it.centerZ - p.z) * (it.centerZ - p.z) }
        }
    }
}

enum class SafariShard(val displayName: String, val biome: SafariBiome, val internalName: String, val rarity: Char) {
    CAVERNFISH("Cavernfish", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_CAVE_FISHING;1", 'f'),
    FLITTER("Flitter", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_FORTUNATE_MINER;1", 'f'),
    SHYWORM("Shyworm", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_SUBTERRANEAN_RESISTANCE;1", 'f'),
    DRIFTLING("Driftling", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_SUBTERRANEAN_RULER;1", 'a'),
    CHUCKWALLA("Chuckwalla", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_SUBTERRANEAN_FORTUNE;1", '9'),
    ROCKMITE("Rockmite", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_CAVERNOUS_TRACKER;1", '9'),
    SCRAPPY("Scrappy", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_SCRAP_CHANCE;1", '9'),
    SNOOZLE("Snoozle", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_SLEEPY_SPREAD;1", '9'),
    GEMZIE("Gemzie", SafariBiome.CAVERN, "ATTRIBUTE_SHARD_DEVOURING_SPREAD;1", '5'),
    FOXTROT("Foxtrot", SafariBiome.FOREST, "ATTRIBUTE_SHARD_FORAGING_SPEED;1", 'f'),
    HONEYBUG("Honeybug", SafariBiome.FOREST, "ATTRIBUTE_SHARD_VISITOR_HONEY;1", 'a'),
    HIDEONFLOOR("Hideonfloor", SafariBiome.FOREST, "ATTRIBUTE_SHARD_WOODLAND_FORTUNE;1", '9'),
    TREEFROG("Treefrog", SafariBiome.FOREST, "ATTRIBUTE_SHARD_FORAGING_FROG;1", 'a'),
    WOODCHUCKER("Woodchucker", SafariBiome.FOREST, "ATTRIBUTE_SHARD_BUILDER_DISCOUNT;1", 'a'),
    FLUFFLING("Fluffling", SafariBiome.FOREST, "ATTRIBUTE_SHARD_FORAGING_TRACKER;1", '9'),
    BLUEBIRD("Bluebird", SafariBiome.FOREST, "ATTRIBUTE_SHARD_AIRBORNE_RULER;1", 'a'),
    PARAKEET("Parakeet", SafariBiome.FOREST, "ATTRIBUTE_SHARD_FLYING_FORTUNE;1", '9'),
    MACAW("Macaw", SafariBiome.FOREST, "ATTRIBUTE_SHARD_SPLENDOR;1", '6'),
    SOLSNATCHER("Solsnatcher", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_SOUL_SNATCHER;1", 'a'),
    BLOODBAT("Bloodbat", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_BARTENDER_DISCOUNT;1", 'a'),
    LITTERBUG("Litterbug", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_BUCKLE_FISHER;1", 'a'),
    AREITA("Areita", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_BATTLE_ARACHNID;1", 'a'),
    DUPLICO("Duplico", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_ARCANE_RULER;1", 'a'),
    GAZER("Gazer", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_ZEALOT_TRACKER;1", 'a'),
    HIDEONWALL("Hideonwall", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_ARCANE_FORTUNE;1", '9'),
    GIMMIEGOLD("Gimmiegold", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_GREEDY_GOBLIN;1", '9'),
    HIDEYHO("Hideyho", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_ELUSIVE_FORTUNE;1", '9'),
    DOOMSPIRAL("Doomspiral", SafariBiome.HAUNTED, "ATTRIBUTE_SHARD_ECHO_OF_TRACKING;1", '6'),
    STRONGARM("Strongarm", SafariBiome.ICY, "ATTRIBUTE_SHARD_FROZEN_RESISTANCE;1", 'f'),
    POLARIS("Polaris", SafariBiome.ICY, "ATTRIBUTE_SHARD_FROZEN_RULER;1", 'a'),
    BILLYGOAT("Billygoat", SafariBiome.ICY, "ATTRIBUTE_SHARD_FROZEN_FORTUNE;1", '9'),
    TEPID("Tepid", SafariBiome.ICY, "ATTRIBUTE_SHARD_LAKE_FISHING;1", 'f'),
    NOZZLENOSE("Nozzlenose", SafariBiome.ICY, "ATTRIBUTE_SHARD_UNDERWATER_TRACKER;1", '9'),
    MANTIS_SHRIMP("Mantis Shrimp", SafariBiome.ICY, "ATTRIBUTE_SHARD_GREAT_TREASURE;1", '9'),
    SHUDDERSQUID("Shuddersquid", SafariBiome.ICY, "ATTRIBUTE_SHARD_YETI_TRACKER;1", 'a'),
    TROODON("Troodon", SafariBiome.ICY, "ATTRIBUTE_SHARD_ESSENCE_OF_FOSSILS;1", '9'),
    WUMPA("Wumpa", SafariBiome.ICY, "ATTRIBUTE_SHARD_COLD_RESISTANCE;1", '6');

    val formattedName get() = "§$rarity$displayName"

    companion object {
        private val index by lazy { entries.associateBy { it.displayName.lowercase(Locale.ROOT) } }
        fun byName(name: String): SafariShard? = index[name.trim().lowercase(Locale.ROOT)]
    }
}

private fun texture(entity: Entity): String? = runCatching {
    when (entity) {
        is Player -> entity.gameProfile.properties()["textures"].firstOrNull()?.value()
        else -> null
    }
}.getOrNull()

private fun decodedContains(texture: String?, needle: String): Boolean {
    if (texture.isNullOrEmpty()) return false
    val json = runCatching { String(Base64.getDecoder().decode(texture), Charsets.UTF_8) }.getOrNull() ?: return false
    return json.contains(needle)
}

/**
 * Safari -> Hideyho Finder (port of Wallahi's, without the auto-accept in chat): a box around Hideyho;
 * its color changes once he hides ("No peeking!"), the box goes away when he's found.
 */
object HideyhoFinder : Listener {
    private const val SKIN_URL = "3504f1f2327a5110e643bb8667082512815fa434a29ed37f4ca83bb16d2db533"

    private enum class Phase { TALK, FIND, DONE }

    private var phase = Phase.TALK

    @Volatile
    var boxes: List<Pair<AABB, () -> dev.ice.config.HitboxSetting>> = emptyList()
        private set

    private val config get() = Config.data.safariFinders

    private fun clear() {
        if (boxes.isNotEmpty()) boxes = emptyList()
    }

    override fun onWorldChange() {
        phase = Phase.TALK
        clear()
    }

    override fun onChat(message: String) {
        if (!config.hideyho.enabled) return
        val lower = message.lowercase(Locale.ROOT)
        if (!lower.contains("hideyho")) return
        phase = when {
            lower.contains("aah! you found me") || lower.contains("capture! you found hideyho") -> Phase.DONE
            lower.contains("no peeking") -> Phase.FIND
            lower.contains("hehe, you found me") -> Phase.TALK
            else -> phase
        }
        if (phase == Phase.DONE) clear()
    }

    override fun onTick(ticks: Int) {
        if (ticks % 5 != 0) return
        if (!config.hideyho.enabled || phase == Phase.DONE || !SafariBiome.inSafari()) {
            clear()
            return
        }
        val level = mc.level ?: return clear()
        val player = mc.player ?: return clear()
        val tags = ArrayList<ArmorStand>()
        val candidates = ArrayList<Player>()
        for (e in level.entitiesForRendering()) {
            if (e.isRemoved || e.distanceToSqr(player) > 200.0 * 200.0) continue
            if (e is ArmorStand) {
                if (e.customName?.string?.contains("hideyho", true) == true) tags += e
            } else if (e is Player && e !== player) candidates += e
        }
        val found = candidates.firstOrNull { isHideyho(it, tags) } ?: return clear()
        val color = if (phase == Phase.TALK) config.hideyho.color.current() else config.hideyhoFindColor.current()
        val s = config.hideyho
        val setting = dev.ice.config.HitboxSetting(color).also { it.style = s.style; it.thickness = s.thickness; it.enabled = true }
        boxes = listOf(found.boundingBox to { setting })
    }

    /** Skin check per player uuid (decoded once). */
    private val skinCache = HashMap<java.util.UUID, Boolean>()

    private fun isHideyho(p: Player, tags: List<ArmorStand>): Boolean {
        if (skinCache.size > 256) skinCache.clear()
        if (skinCache.getOrPut(p.uuid) { decodedContains(texture(p), SKIN_URL) }) return true
        // Real players are in the tab list; NPCs aren't
        if (mc.connection?.getPlayerInfo(p.uuid) != null) return false
        if (SkyBlockData.stripColor((p.customName ?: p.name).string).contains("hideyho", true)) return true
        return tags.any { t ->
            val dx = t.x - p.x
            val dz = t.z - p.z
            val dy = t.y - p.y
            dx * dx + dz * dz <= 9.0 && dy in -1.0..5.0
        }
    }
}

/** Safari -> Rockmite Finder (port of Wallahi's): boxes on the Rockmite mounds in the Cavern biome. */
object RockmiteFinder : Listener {
    private const val MOUND_TEXTURE = "5dbaab74d1acd0abe9d04abe9928725de5d4495fcb63b647228caf6944c20800"
    /** Is this item display a mound (decoded once per entity). */
    private val moundCache = HashMap<Int, Boolean>()

    @Volatile
    var boxes: List<Pair<AABB, () -> dev.ice.config.HitboxSetting>> = emptyList()
        private set

    private val config get() = Config.data.safariFinders

    private fun clear() {
        if (boxes.isNotEmpty()) boxes = emptyList()
    }

    override fun onWorldChange() {
        clear()
        moundCache.clear()
    }

    override fun onTick(ticks: Int) {
        if (ticks % 5 != 0) return
        if (!config.rockmite.enabled || SafariBiome.current() != SafariBiome.CAVERN) return clear()
        val level = mc.level ?: return clear()
        val player = mc.player ?: return clear()
        val found = ArrayList<AABB>()
        for (e in level.entitiesForRendering()) {
            if (e !is Display.ItemDisplay || e.isRemoved || e.distanceToSqr(player) > 150.0 * 150.0) continue
            val mound = moundCache.getOrPut(e.id) {
                val stack = runCatching { e.itemRenderState()?.itemStack() }.getOrNull()
                if (stack == null || stack.isEmpty) return@getOrPut false
                val tex = runCatching { stack.get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures")?.firstOrNull()?.value() }.getOrNull()
                decodedContains(tex, MOUND_TEXTURE)
            }
            if (mound) found += bounds(e.boundingBox)
        }
        if (moundCache.size > 512) moundCache.clear()
        val s = config.rockmite
        boxes = found.map { it to { s } }
    }

    private fun bounds(b: AABB): AABB {
        val cx = (b.minX + b.maxX) / 2
        val cy = (b.minY + b.maxY) / 2
        val cz = (b.minZ + b.maxZ) / 2
        val half = maxOf((b.maxX - b.minX) / 2, (b.maxZ - b.minZ) / 2, 0.5)
        val halfY = maxOf((b.maxY - b.minY) / 2, 0.5)
        return AABB(cx - half, cy - halfY, cz - half, cx + half, cy + halfY, cz + half)
    }
}

/**
 * Safari -> Safari Shard Checklist (Wallahi's "Safari Shards"): which shards of each biome you haven't caught
 * in this lobby yet; optional "[Cavern] Done!" in party chat when a biome is complete.
 */
object SafariShardChecklist : HudFeature {
    override val label = "Safari Shard Checklist"
    private val collected = HashSet<SafariShard>()
    private val announced = HashSet<SafariBiome>()
    private val pending = ArrayDeque<String>()
    private val caughtPattern = Regex("^You caught(?: an?)?(?: x(\\d+))? (.+) Shards?!$")
    private val lootSharePattern = Regex("^LOOT SHARE!? You received (?:an?|(\\d+)x?) (.+) Shards? (?:for assisting .*|from .*)!$")
    private val capturedPattern = Regex("^CAPTURE! You (?:caught an?|found) .+ and (?:gained|as a reward (?:he|she|they|it) gave you) (?:an?|(\\d+)x) (.+) Shard!$")

    private val config get() = Config.data.safariFinders.shards
    override val position: Position get() = config.position
    override val defaultPosition: Position get() = SafariShardsConfig.DEFAULT_POSITION
    override fun isEnabled() = config.enabled && SafariBiome.inSafari()
    override fun shownInEditor() = config.enabled

    override fun onWorldChange() {
        collected.clear()
        announced.clear()
        pending.clear()
    }

    override fun onChat(message: String) {
        if (!config.enabled) return
        val text = SkyBlockData.stripColor(message).trim()
        val m = caughtPattern.matchEntire(text) ?: lootSharePattern.matchEntire(text) ?: capturedPattern.matchEntire(text) ?: return
        val shard = SafariShard.byName(m.groupValues[2]) ?: return
        if (!collected.add(shard)) return
        val biome = shard.biome
        if (!config.announceDone || caughtIn(biome) < biome.shards.size || !announced.add(biome)) return
        val msg = "[${biome.displayName}] Done!"
        val inParty = PartyTracker.isInParty() || SkyBlockData.tabLines.any { SkyBlockData.stripColor(it).trim().startsWith("Party") }
        pending.addLast(if (inParty) "pc $msg" else msg)
    }

    override fun onTick(ticks: Int) {
        while (pending.isNotEmpty()) {
            val cmd = pending.removeFirst()
            if (cmd.startsWith("pc ")) Meow.bySelf { mc.player?.connection?.sendCommand(cmd) } else Chat.send("§a$cmd")
        }
    }

    private fun caughtIn(biome: SafariBiome) = biome.shards.count { it in collected }

    override fun lines(): List<HudLine> {
        if (!config.enabled) return emptyList()
        if (!SafariBiome.inSafari()) return emptyList()
        val current = SafariBiome.current()
        val out = ArrayList<HudLine>(24)
        if (current != null) {
            addBiome(out, current, true)
            for (b in SafariBiome.entries) if (b != current) addBiome(out, b, false)
        } else {
            for (b in SafariBiome.entries) addBiome(out, b, true)
        }
        return out
    }

    private fun addBiome(out: MutableList<HudLine>, biome: SafariBiome, detailed: Boolean) {
        val shards = biome.shards
        val caught = shards.count { it in collected }
        val missing = shards.size - caught
        out += HudLine(
            if (missing == 0) "${biome.color}${biome.displayName} §7- §adone §8($caught/${shards.size})"
            else "${biome.color}${biome.displayName} §7- §c$missing left §8($caught/${shards.size})",
        )
        if (!detailed) return
        for (s in shards) if (s !in collected) out += HudLine("§8 - ${s.formattedName}", smallIcon = NeuItems.icon(s.internalName))
    }

    override fun previewLines() = listOf(
        HudLine("§6Cavern §7- §c6 left §8(3/9)"),
        HudLine("§8 - §fCavernfish"),
        HudLine("§8 - §fFlitter"),
        HudLine("§2Forest §7- §adone §8(9/9)"),
        HudLine("§5Haunted §7- §c7 left §8(3/10)"),
        HudLine("§9Icy §7- §c4 left §8(5/9)"),
    )
}
