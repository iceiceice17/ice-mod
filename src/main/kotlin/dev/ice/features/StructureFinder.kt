package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.utils.Chat
import net.minecraft.client.multiplayer.ClientLevel
import net.minecraft.world.InteractionHand
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Mining -> Structure Finder (Crystal Hollows, port of Wallahi's).
 * Wishing Compass: use it twice from two spots, the green particle lines are read and crossed -> a marker on the
 * structure of that region (Jungle Temple / Odawa, Mines of Divan, Goblin Queen's Den / King Yolkar, Lost Precursor
 * City, Khazad-dûm). Auto mark: inside a structure (sidebar area) its building blocks are scanned and the centre marked.
 * Only reads particles / blocks the client already has; sends nothing.
 */
object StructureFinder : Listener {
    enum class Target(val label: String, val color: String) {
        JUNGLE_TEMPLE("Jungle Temple", "§5"),
        MINES_OF_DIVAN("Mines of Divan", "§a"),
        GOBLIN_QUEENS_DEN("Goblin Queen's Den", "§6"),
        LOST_PRECURSOR_CITY("Lost Precursor City", "§b"),
        KHAZAD_DUM("Khazad-dûm", "§e"),
        KING_YOLKAR("King Yolkar", "§c"),
        ODAWA("Odawa", "§d"),
        UNKNOWN("Unknown", "§f"),
    }

    private enum class Zone(val crystal: String?) {
        NUCLEUS(null), JUNGLE("Amethyst"), MITHRIL("Jade"), GOBLIN("Amber"), PRECURSOR("Sapphire"), MAGMA("Topaz")
    }

    private enum class State { IDLE, FIRST, WAITING, SECOND }

    private val zones = listOf(
        Zone.NUCLEUS to AABB(462.0, 63.0, 461.0, 564.0, 181.0, 565.0),
        Zone.JUNGLE to AABB(201.0, 63.0, 201.0, 513.0, 189.0, 513.0),
        Zone.MITHRIL to AABB(512.0, 63.0, 201.0, 824.0, 189.0, 513.0),
        Zone.GOBLIN to AABB(201.0, 63.0, 512.0, 513.0, 189.0, 824.0),
        Zone.PRECURSOR to AABB(512.0, 63.0, 512.0, 824.0, 189.0, 824.0),
        Zone.MAGMA to AABB(201.0, 30.0, 201.0, 824.0, 64.0, 824.0),
    )

    private val structureAreas = linkedMapOf(
        "Mines of Divan" to Target.MINES_OF_DIVAN,
        "Jungle Temple" to Target.JUNGLE_TEMPLE,
        "Goblin Queen's Den" to Target.GOBLIN_QUEENS_DEN,
        "Lost Precursor City" to Target.LOST_PRECURSOR_CITY,
        "Khazad-dûm" to Target.KHAZAD_DUM,
    )

    private val terrainBlocks: Set<Block> by lazy {
        buildSet {
            addAll(
                listOf(
                    Blocks.AIR, Blocks.CAVE_AIR, Blocks.VOID_AIR, Blocks.WATER, Blocks.LAVA, Blocks.BEDROCK, Blocks.STONE,
                    Blocks.COBBLESTONE, Blocks.DIRT, Blocks.GRAVEL, Blocks.CLAY, Blocks.SAND, Blocks.SANDSTONE, Blocks.SNOW,
                    Blocks.ICE, Blocks.PACKED_ICE, Blocks.COAL_ORE, Blocks.IRON_ORE, Blocks.GOLD_ORE, Blocks.LAPIS_ORE,
                    Blocks.REDSTONE_ORE, Blocks.EMERALD_ORE, Blocks.DIAMOND_ORE, Blocks.NETHER_QUARTZ_ORE, Blocks.COPPER_ORE,
                    Blocks.PRISMARINE, Blocks.PRISMARINE_BRICKS, Blocks.DARK_PRISMARINE, Blocks.TERRACOTTA, Blocks.JUNGLE_LOG,
                    Blocks.JUNGLE_LEAVES, Blocks.OAK_LEAVES, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.BARRIER,
                    Blocks.LIGHT, Blocks.STRUCTURE_VOID,
                ),
            )
            addAll(Blocks.STAINED_GLASS.asList())
            addAll(Blocks.STAINED_GLASS_PANE.asList())
            addAll(Blocks.DYED_TERRACOTTA.asList())
            addAll(Blocks.WOOL.asList())
        }
    }

    private val JUNGLE_TEMPLE_DOOR = Vec3(-57.0, 36.0, -21.0)
    private const val LINE_PARTICLES = 25

    private var state = State.IDLE
    private var startOne = Vec3.ZERO
    private var startTwo = Vec3.ZERO
    private var directionOne = Vec3.ZERO
    private var directionTwo = Vec3.ZERO
    private var usedOne = 0
    private var usedTwo = 0
    private var lastParticleAt = 0L
    private var lastParticlePos = Vec3.ZERO

    /** Marked structures (read by the world renderer). */
    @Volatile
    var markers: List<Pair<String, Vec3>> = emptyList()
        private set
    private val markerMap = LinkedHashMap<Target, Vec3>()

    private val bounds = HashMap<Target, Bounds>()
    private val autoMarked = HashSet<Target>()
    private var inside: Target? = null
    private var insideScans = 0
    private var lastScanAt: Vec3? = null

    private val config get() = Config.mining.structureFinder

    private fun inHollows() = SkyBlockData.stableIsland.equals("Crystal Hollows", ignoreCase = true)

    fun shown(): List<Pair<String, Vec3>> = if (config.enabled && inHollows()) markers else emptyList()

    private fun zoneOf(pos: Vec3): Zone = zones.firstOrNull { it.second.contains(pos) }?.first ?: Zone.NUCLEUS
    private fun zoneBox(zone: Zone): AABB? = zones.firstOrNull { it.first == zone }?.second

    private fun crystalFound(zone: Zone): Boolean {
        val crystal = zone.crystal ?: return false
        val lines = SkyBlockData.widget("Crystals") ?: return false
        return lines.none { it.contains(crystal, true) && it.contains("Not Found", true) }
    }

    private fun hasKingsScent() = (SkyBlockData.widget("Active Effects") ?: emptyList()).any { it.contains("King", true) && it.contains("Scent", true) }

    private fun hasJungleKey(): Boolean {
        val inv = mc.player?.inventory ?: return false
        for (i in 0 until inv.containerSize) {
            val s = inv.getItem(i)
            if (!s.isEmpty && SkyBlockData.skyBlockId(s) == "JUNGLE_KEY") return true
        }
        return false
    }

    private fun holdingCompass(): Boolean {
        val p = mc.player ?: return false
        return InteractionHand.entries.any { SkyBlockData.skyBlockId(p.getItemInHand(it)) == "WISHING_COMPASS" }
    }

    private fun targetFor(zone: Zone): Target = when (zone) {
        Zone.JUNGLE -> if (hasJungleKey()) Target.JUNGLE_TEMPLE else Target.ODAWA
        Zone.MITHRIL -> Target.MINES_OF_DIVAN
        Zone.GOBLIN -> if (hasKingsScent()) Target.GOBLIN_QUEENS_DEN else Target.KING_YOLKAR
        Zone.PRECURSOR -> Target.LOST_PRECURSOR_CITY
        Zone.MAGMA -> Target.KHAZAD_DUM
        Zone.NUCLEUS -> Target.UNKNOWN
    }

    /** Right click (Minecraft.startUseItem). */
    @JvmStatic
    fun onUseItem() {
        if (!config.enabled || !holdingCompass() || !inHollows()) return
        val player = mc.player ?: return
        val eye = player.position().add(0.0, 1.62, 0.0)
        val zone = zoneOf(eye)
        when (state) {
            State.IDLE -> {
                if (zone == Zone.NUCLEUS) {
                    Chat.send("§7Structure finder: use the compass outside the Nucleus.")
                    return
                }
                startFirst(eye)
            }
            State.WAITING -> {
                if (startOne.distanceTo(eye) < 8.0) {
                    Chat.send("§7Structure finder: walk a few blocks further and use the compass again.")
                    return
                }
                if (zoneOf(startOne) != zone) {
                    Chat.send("§7Structure finder: you changed region - starting over.")
                    startFirst(eye)
                    return
                }
                state = State.SECOND
                startTwo = eye
                directionTwo = Vec3.ZERO
                usedTwo = 0
                lastParticleAt = System.currentTimeMillis()
                lastParticlePos = eye
            }
            State.FIRST, State.SECOND -> {
                if (System.currentTimeMillis() - lastParticleAt < 500L) {
                    Chat.send("§7Structure finder: wait for the compass line to finish.")
                    return
                }
                startFirst(eye)
            }
        }
    }

    private fun startFirst(eye: Vec3) {
        state = State.FIRST
        startOne = eye
        directionOne = Vec3.ZERO
        usedOne = 0
        lastParticleAt = System.currentTimeMillis()
        lastParticlePos = eye
    }

    /** A HAPPY_VILLAGER particle packet (the compass line). */
    @JvmStatic
    fun onParticle(x: Double, y: Double, z: Double) {
        if (state != State.FIRST && state != State.SECOND) return
        if (!config.enabled || !inHollows()) return
        val pos = Vec3(x, y, z)
        lastParticleAt = System.currentTimeMillis()
        if (pos.distanceTo(lastParticlePos) > 0.9) return
        lastParticlePos = pos
        val start = if (state == State.FIRST) startOne else startTwo
        val dir = pos.subtract(start)
        if (dir.lengthSqr() < 1.0E-6) return
        val step = dir.normalize().scale(0.04)
        if (state == State.FIRST) {
            directionOne = directionOne.add(step)
            if (++usedOne >= LINE_PARTICLES) state = State.WAITING
        } else {
            directionTwo = directionTwo.add(step)
            if (++usedTwo >= LINE_PARTICLES) solve()
        }
    }

    private fun intersect(p1: Vec3, d1: Vec3, p2: Vec3, d2: Vec3): Vec3? {
        val a = d1.dot(d1)
        val b = d1.dot(d2)
        val c = d2.dot(d2)
        val den = a * c - b * b
        if (Math.abs(den) < 1.0E-6) return null
        val w = p1.subtract(p2)
        val d = d1.dot(w)
        val e = d2.dot(w)
        val t = (b * e - c * d) / den
        val s = (a * e - b * d) / den
        val one = p1.add(d1.scale(t))
        val two = p2.add(d2.scale(s))
        if (one.distanceTo(two) > 5.0) return null
        return one.add(two).scale(0.5)
    }

    private fun solve() {
        state = State.IDLE
        usedOne = 0
        usedTwo = 0
        val target = intersect(startOne, directionOne, startTwo, directionTwo)
        if (target == null) {
            Chat.send("§cStructure finder: could not locate the structure - try again from another spot.")
            return
        }
        val zone = zoneOf(startOne)
        var structure = if (crystalFound(zone)) Target.UNKNOWN else targetFor(zone)
        val box = zoneBox(zone)
        if (box != null && !box.inflate(100.0, 0.0, 100.0).contains(target)) structure = Target.UNKNOWN
        val location = if (structure == Target.JUNGLE_TEMPLE) target.add(JUNGLE_TEMPLE_DOOR) else target
        markerMap[structure] = location
        rebuild()
        Chat.send("§7Structure finder: ${structure.color}${structure.label}§7 at §b${location.x.toInt()} ${location.y.toInt()} ${location.z.toInt()}§7.")
    }

    private fun rebuild() {
        markers = markerMap.map { (t, v) -> (t.color + t.label) to Vec3(Math.floor(v.x) + 0.5, Math.floor(v.y), Math.floor(v.z) + 0.5) }
    }

    private fun normalise(text: String) = text.replace('’', '\'').lowercase()

    private fun insideStructure(): Target? {
        for (line in SkyBlockData.scoreboardLines) {
            val text = normalise(SkyBlockData.stripColor(line))
            for ((name, target) in structureAreas) if (text.contains(normalise(name))) return target
        }
        return null
    }

    override fun onTick(ticks: Int) {
        if (!config.enabled || !config.autoMark || !inHollows()) return
        // The sidebar area changes rarely: read once a second (the scan itself is every 5 s)
        if (ticks % 20 != 0) return
        val target = insideStructure()
        if (target == null) {
            inside = null
            insideScans = 0
            lastScanAt = null
            return
        }
        if (target != inside) {
            inside = target
            insideScans = 0
            lastScanAt = null
        }
        if (insideScans >= 24 || ticks % 100 != 0) return
        val level = mc.level ?: return
        val player = mc.player ?: return
        val position = player.position()
        if ((lastScanAt?.distanceTo(position) ?: Double.MAX_VALUE) < 24.0) return
        insideScans++
        lastScanAt = position
        val box = bounds.getOrPut(target) { Bounds() }
        runCatching { scan(level, player.blockX, player.blockZ, box) }
        if (box.blocks < 40 || box.span > 300.0) return
        val centre = box.centre()
        val current = markerMap[target]
        if (current != null && current.distanceTo(centre) < 6.0) return
        markerMap[target] = centre
        rebuild()
        if (autoMarked.add(target)) {
            Chat.send("§7Structure finder: §b${target.label}§7 marked at §b${centre.x.toInt()} ${centre.y.toInt()} ${centre.z.toInt()}§7.")
        }
    }

    private fun isStructureBlock(s: BlockState) = !s.isAir && !s.liquid() && s.block !in terrainBlocks

    /** Building blocks in the chunks around (radius 5, every 2nd block). */
    private fun scan(level: ClientLevel, blockX: Int, blockZ: Int, box: Bounds) {
        val cx0 = blockX shr 4
        val cz0 = blockZ shr 4
        val radius = 5
        for (dx in -radius..radius) for (dz in -radius..radius) {
            val chunkX = cx0 + dx
            val chunkZ = cz0 + dz
            val chunk = level.getChunk(chunkX, chunkZ, ChunkStatus.FULL, false) ?: continue
            val sections = chunk.sections
            for (index in sections.indices) {
                val section = sections[index] ?: continue
                if (section.hasOnlyAir() || !section.maybeHas { isStructureBlock(it) }) continue
                val baseY = level.getSectionYFromSectionIndex(index) * 16
                for (y in 0 until 16 step 2) for (x in 0 until 16 step 2) for (z in 0 until 16 step 2) {
                    if (isStructureBlock(section.getBlockState(x, y, z))) {
                        box.add(chunkX * 16 + x + 0.5, baseY + y + 0.5, chunkZ * 16 + z + 0.5)
                    }
                }
            }
        }
    }

    override fun onChat(message: String) {
        if (!config.enabled) return
        if (message.contains("Wishing Compass", true) && message.contains("locate anything", true)) {
            state = State.IDLE
            usedOne = 0
            usedTwo = 0
            Chat.send("§7Structure finder: the compass found nothing here - that structure is not in this lobby.")
        }
    }

    override fun onWorldChange() {
        state = State.IDLE
        usedOne = 0
        usedTwo = 0
        markerMap.clear()
        markers = emptyList()
        bounds.clear()
        autoMarked.clear()
        inside = null
        insideScans = 0
        lastScanAt = null
    }

    /** Extents of the building blocks seen; centre = mean of 4-block cells. */
    private class Bounds {
        var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE
        var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
        var minZ = Double.MAX_VALUE; var maxZ = -Double.MAX_VALUE
        var blocks = 0
        private val cells = HashSet<Long>()

        fun add(x: Double, y: Double, z: Double) {
            if (x < minX) minX = x; if (x > maxX) maxX = x
            if (y < minY) minY = y; if (y > maxY) maxY = y
            if (z < minZ) minZ = z; if (z > maxZ) maxZ = z
            blocks++
            if (cells.size < 20000) {
                val cx = Math.floor(x).toLong() / 4
                val cy = Math.floor(y).toLong() / 4
                val cz = Math.floor(z).toLong() / 4
                cells += ((cx and 0x1FFFFFL) shl 42) or ((cy and 0x1FFFFFL) shl 21) or (cz and 0x1FFFFFL)
            }
        }

        val span get() = maxOf(maxX - minX, maxZ - minZ)

        fun centre(): Vec3 {
            if (cells.isEmpty()) return Vec3((minX + maxX) / 2, (minY + maxY) / 2, (minZ + maxZ) / 2)
            var sx = 0.0; var sy = 0.0; var sz = 0.0
            for (key in cells) {
                sx += (key ushr 42 and 0x1FFFFFL) * 4.0 + 2.0
                sy += (key ushr 21 and 0x1FFFFFL) * 4.0 + 2.0
                sz += (key and 0x1FFFFFL) * 4.0 + 2.0
            }
            val n = cells.size.toDouble()
            return Vec3(sx / n, sy / n, sz / n)
        }
    }
}
