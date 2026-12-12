package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HitboxSetting
import dev.ice.render.TitleOverlay
import dev.ice.utils.Sounds
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.Display
import net.minecraft.world.item.Items
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.status.ChunkStatus
import net.minecraft.world.phys.AABB

/**
 * Safari -> Mob Finder -> Honeybug: Honeybugs come out of bee nests (the yellow natural ones).
 * Found by the block itself, not its block entity: Hypixel doesn't send the nests' block entities, so the client
 * only had them for nests that changed - most nests were never found. Every loaded chunk is looked through once
 * (its sections without a bee nest in their palette are skipped, so it's cheap) and kept until it unloads;
 * a slow rescan of the loaded chunks catches nests placed / broken later.
 */
object BeeFinder : Listener {
    /** Bee nests by chunk (chunk pos as long). */
    private val nests = HashMap<Long, List<BlockPos>>()
    /** Chunks still to look through (newly loaded). */
    private val queue = ArrayDeque<Long>()
    private val queued = HashSet<Long>()

    @Volatile var boxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList(); private set

    private val config get() = Config.data.safariFinders

    private fun clear() {
        if (boxes.isNotEmpty()) boxes = emptyList()
    }

    private fun reset() {
        nests.clear()
        queue.clear()
        queued.clear()
        clear()
    }

    override fun onWorldChange() = reset()

    private fun scan(level: net.minecraft.client.multiplayer.ClientLevel, key: Long): List<BlockPos>? {
        val chunk = level.chunkSource.getChunk(net.minecraft.world.level.ChunkPos.getX(key), net.minecraft.world.level.ChunkPos.getZ(key), ChunkStatus.FULL, false)
            ?: return null
        val found = ArrayList<BlockPos>()
        val sections = chunk.sections
        for (i in sections.indices) {
            val section = sections[i]
            if (section.hasOnlyAir() || !section.maybeHas { it.`is`(Blocks.BEE_NEST) }) continue
            val baseY = chunk.getSectionYFromSectionIndex(i) shl 4
            for (y in 0 until 16) for (z in 0 until 16) for (x in 0 until 16) {
                if (section.getBlockState(x, y, z).`is`(Blocks.BEE_NEST)) {
                    found += BlockPos(chunk.pos.minBlockX + x, baseY + y, chunk.pos.minBlockZ + z)
                }
            }
        }
        return found
    }

    override fun onTick(ticks: Int) {
        if (!config.bee.enabled || !SafariBiome.inSafari()) {
            if (nests.isNotEmpty() || queued.isNotEmpty()) reset() else clear()
            return
        }
        val level = mc.level ?: return clear()
        val player = mc.player ?: return clear()
        // Every second: queue the loaded chunks not known yet, drop the unloaded ones; every 10 s everything again
        if (ticks % 20 == 0) {
            val radius = mc.options.renderDistance().get() + 1
            val cx = player.blockPosition().x shr 4
            val cz = player.blockPosition().z shr 4
            val rescan = ticks % 200 == 0
            val loaded = HashSet<Long>()
            for (x in cx - radius..cx + radius) for (z in cz - radius..cz + radius) {
                if (!level.chunkSource.hasChunk(x, z)) continue
                val key = net.minecraft.world.level.ChunkPos.pack(x, z)
                loaded += key
                if ((rescan || key !in nests) && queued.add(key)) queue.addLast(key)
            }
            nests.keys.retainAll(loaded)
        }
        // A few chunks per tick (no stutter when many load at once)
        var budget = 8
        while (budget-- > 0) {
            val key = queue.removeFirstOrNull() ?: break
            queued.remove(key)
            scan(level, key)?.let { nests[key] = it }
        }
        if (ticks % 5 != 0) return
        val hives = nests.values.flatten()
        if (hives.isEmpty()) return clear()
        val s = config.bee
        val found = hives.map { AABB(it) }
        boxes = found.map { it to { s } }
    }
}

/**
 * Safari -> Mob Finder -> Duplico (Haunted biome): it looks like a random block, often out of place.
 * Like Skyblocker: an item display with a position interpolation of 3 ticks that isn't a head (Gimmiegold)
 * or a purple shulker box (a moving Hideonwall).
 */
object DuplicoFinder : Listener {
    @Volatile var boxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList(); private set

    private val config get() = Config.data.safariFinders

    private fun clear() {
        if (boxes.isNotEmpty()) boxes = emptyList()
    }

    override fun onWorldChange() = clear()

    private fun isDuplico(d: Display.ItemDisplay): Boolean {
        if ((d as dev.ice.mixin.DisplayAccessor).`ice$getPosRotInterpolationDuration`() != 3) return false
        val stack = runCatching { d.itemRenderState()?.itemStack() }.getOrNull() ?: return false
        if (stack.isEmpty || stack.`is`(Items.PLAYER_HEAD)) return false
        return BuiltInRegistries.ITEM.getKey(stack.item).path != "purple_shulker_box"
    }

    override fun onTick(ticks: Int) {
        if (ticks % 5 != 0) return
        if (!config.duplico.enabled || SafariBiome.current() != SafariBiome.HAUNTED) return clear()
        val level = mc.level ?: return clear()
        val player = mc.player ?: return clear()
        val found = ArrayList<Display.ItemDisplay>()
        for (e in level.entitiesForRendering()) {
            if (e !is Display.ItemDisplay || e.isRemoved || e.distanceToSqr(player) > 128.0 * 128.0) continue
            if (isDuplico(e)) found += e
        }
        if (found.isEmpty()) return clear()
        val s = config.duplico
        fun box(d: Display.ItemDisplay) = AABB(d.x - 0.5, d.y - 0.5, d.z - 0.5, d.x + 0.5, d.y + 0.5, d.z + 0.5)
        boxes = found.map { box(it) to { s } }
    }
}

/**
 * Safari -> Mob Finder -> Sparkling Alert: a title (+ sound) when a SPARKLING critter shows up.
 * Like Skyblocker's "Highlight Sparkling Critters": the critter's name tag (armor stand) contains "SPARKLING" (upper case).
 */
object SparklingAlert : Listener {
    /** Name tags already alerted (entity ids), so one critter = one alert. */
    private val seen = HashSet<Int>()

    private val config get() = Config.data.safariFinders

    override fun onWorldChange() = seen.clear()

    override fun onTick(ticks: Int) {
        if (!config.sparkling || ticks % 5 != 0 || !SafariBiome.inSafari()) return
        val level = mc.level ?: return
        val player = mc.player ?: return
        for (e in level.entitiesForRendering()) {
            if (e !is ArmorStand || e.isRemoved || e.id in seen) continue
            val name = e.customName?.string ?: continue
            if (!name.contains("SPARKLING")) continue
            if (e.distanceToSqr(player) > 128.0 * 128.0) continue
            seen += e.id
            TitleOverlay.show(config.sparklingText.ifBlank { "SPARKLING CRITTER!" }, 3000L, argb = config.sparklingColor.current())
            Sounds.playWarning(Sounds.Alert.SPARKLING)
            break
        }
        if (seen.size > 256) seen.clear()
    }
}
