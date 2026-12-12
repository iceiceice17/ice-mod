package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HotspotConfig
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import net.minecraft.core.BlockPos
import net.minecraft.core.particles.DustParticleOptions
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.AABB

/**
 * Fishing -> HotSpot (like SkyOcean HotspotAPI / Feesh):
 *  - HotSpot Finder: hotspots by their name tags ("HOTSPOT" and the perk line under it, e.g. "+15☯ Fishing Wisdom");
 *    a new one is announced in chat (perk, coordinates, distance) with an optional title, only on the islands
 *    picked in its gear menu (Backwater Bayou, Lotus Atoll, Crimson Isle);
 *  - HotSpot Radius: the hotspot area on the water is drawn (outline ring, filled disc or both, depth tested).
 *    The radius comes from the pink dust particles of the hotspot edge (Crimson Isle: smoke), the most common
 *    distance from the center wins (SkyOcean); 3 blocks until particles were seen. The circle is on the
 *    water / lava surface under the name tag.
 * Color: the setting's color, or by perk (Sea Creature Chance dark aqua, Fishing Speed aqua, Double Hook blue,
 * Treasure / Trophy gold, Shard yellow, other light purple - SkyOcean colors).
 */
object Hotspots : Listener {
    private val config: HotspotConfig get() = Config.data.fishing.hotspot

    class Hotspot(val standId: Int, var x: Double, var z: Double) {
        var perk: String? = null
        /** Water / lava surface under the name tag (null = not found yet). */
        var surfaceY: Double? = null
        var radius: Double? = null
        val radiusCounts = HashMap<Double, Int>()
        var announced = false
    }

    private val hotspots = HashMap<Int, Hotspot>()

    /** Shown hotspots for HitboxRenderer (center x, surface y, z, radius, ARGB). */
    @Volatile
    var circles: List<Circle> = emptyList()
        private set

    class Circle(val x: Double, val y: Double, val z: Double, val radius: Double, val perk: String?)

    /** Finder waypoints: hotspots on the finder islands (x, y, z, perk). */
    @Volatile
    var waypoints: List<Circle> = emptyList()
        private set

    private val perkPattern = Regex("^\\+[\\d.]+.? .+|.*Chance of .+ Shard.*")

    private const val PINK_R = 1.0f
    private const val PINK_G = 0.4117647f
    private const val PINK_B = 0.7058824f

    /** Color by the perk text (SkyOcean HotspotType). */
    fun perkColor(perk: String?): Int = when {
        perk == null -> 0xFFFF55FF.toInt()
        perk.contains("Sea Creature Chance") -> 0xFF00AAAA.toInt()
        perk.contains("Fishing Speed") -> 0xFF55FFFF.toInt()
        perk.contains("Double Hook") -> 0xFF5555FF.toInt()
        perk.contains("Treasure") || perk.contains("Trophy") -> 0xFFFFAA00.toInt()
        perk.contains("Shard") -> 0xFFFFFF55.toInt()
        else -> 0xFFFF55FF.toInt()
    }

    /** The finder only announces on the islands picked in its gear menu (all three by default). */
    private fun finderIsland(): Boolean {
        val island = SkyBlockData.currentIsland ?: return false
        val key = HotspotConfig.FINDER_ISLANDS.firstOrNull { it.equals(island, ignoreCase = true) } ?: return false
        return config.finderIslands[key] ?: true
    }

    private fun anyEnabled() = config.finder || config.radius.enabled || Config.data.fishing.hideHotspotParticles || config.hideFireVeil

    override fun onTick(ticks: Int) {
        if (!anyEnabled() || ticks % 10 != 0) {
            if (!anyEnabled() && circles.isNotEmpty()) circles = emptyList()
            return
        }
        val level = mc.level ?: return
        val player = mc.player ?: return
        // Gone name tags
        hotspots.entries.removeIf { (id, _) -> level.getEntity(id)?.isRemoved != false }
        // As far as the client knows entities (the server decides how far armor stands are sent)
        val area = player.boundingBox.inflate(512.0, 256.0, 512.0)
        for (stand in level.getEntitiesOfClass(ArmorStand::class.java, area) { it.hasCustomName() }) {
            val name = SkyBlockData.stripColor(stand.customName?.string ?: continue).trim()
            if (name != "HOTSPOT") continue
            val hotspot = hotspots.getOrPut(stand.id) { Hotspot(stand.id, stand.x, stand.z) }
            hotspot.x = stand.x
            hotspot.z = stand.z
            if (hotspot.perk == null) {
                // The perk line: a name tag right under "HOTSPOT"
                hotspot.perk = level.getEntitiesOfClass(ArmorStand::class.java, AABB(stand.x - 0.6, stand.y - 1.2, stand.z - 0.6, stand.x + 0.6, stand.y, stand.z + 0.6)) { it.id != stand.id && it.hasCustomName() }
                    .map { SkyBlockData.stripColor(it.customName!!.string).trim() }
                    .firstOrNull { perkPattern.matches(it) }
            }
            if (hotspot.surfaceY == null) hotspot.surfaceY = surface(stand)
            if (!hotspot.announced && config.finder && hotspot.perk != null && finderIsland()) {
                hotspot.announced = true
                announce(hotspot, Math.sqrt(player.distanceToSqr(stand.x, stand.y, stand.z)))
            }
        }
        waypoints = if (!config.finder || !config.waypoint || !finderIsland()) emptyList() else hotspots.values.mapNotNull { h ->
            Circle(h.x, h.surfaceY ?: continueY(h), h.z, h.radius ?: 3.0, h.perk)
        }
        circles = if (!config.radius.enabled) emptyList() else hotspots.values.mapNotNull { h ->
            val y = h.surfaceY ?: return@mapNotNull null
            Circle(h.x, y + 0.05, h.z, h.radius ?: 3.0, h.perk)
        }
    }

    /** The liquid surface up to 4 blocks under the name tag. */
    private fun surface(stand: ArmorStand): Double? {
        val level = mc.level ?: return null
        var pos = BlockPos.containing(stand.x, stand.y, stand.z)
        repeat(5) {
            val fluid = level.getFluidState(pos)
            if (!fluid.isEmpty) return pos.y + fluid.getHeight(level, pos).toDouble()
            pos = pos.below()
        }
        return null
    }

    private val nonAscii = Regex("[^\\x20-\\x7E]")
    private val spaces = Regex("\\s+")

    private fun announce(h: Hotspot, distance: Double) {
        val color = when (perkColor(h.perk)) {
            0xFF00AAAA.toInt() -> "§3"
            0xFF55FFFF.toInt() -> "§b"
            0xFF5555FF.toInt() -> "§9"
            0xFFFFAA00.toInt() -> "§6"
            0xFFFFFF55.toInt() -> "§e"
            else -> "§d"
        }
        // Without the bonus amount: "+15☂ Fishing Speed" -> "Fishing Speed"
        val perkName = h.perk ?: "Unknown"
        Chat.send("§d§lHOTSPOT §7found: $color$perkName §7at §f${h.x.toInt()} ${h.surfaceY?.toInt() ?: "?"} ${h.z.toInt()} §7(${distance.toInt()}m)")
        // Share (Feesh HotspotFoundMessage): "x: 1, y: 2, z: 3 | +15☯ Fishing Wisdom Hotspot"
        val y = h.surfaceY ?: (mc.level?.getEntity(h.standId)?.y ?: 0.0)
        // Plain text only: the perk icon ("+2⚓ Double Hook Chance") and other symbols aren't sent
        val perk = (h.perk ?: "").replace(nonAscii, "").replace(spaces, " ").trim()
        val text = "x: ${Math.round(h.x)}, y: ${Math.round(y)}, z: ${Math.round(h.z)} | $perk Hotspot"
        run {
            // All chat needs something unique, Hypixel blocks the same message twice
            val id = "@" + (1..6).map { (('a'..'z') + ('0'..'9')).random() }.joinToString("")
            val line = net.minecraft.network.chat.Component.literal("§f§lI§b§lC§3§lE §8» §7Share hotspot: ")
                .append(SeaCreatureFeatures.clickable("§9§l[PARTY]", "/pc $text", "Send to party chat"))
                .append(net.minecraft.network.chat.Component.literal(" "))
                .append(SeaCreatureFeatures.clickable("§e§l[ALL]", "/ac $text | $id", "Send to all chat"))
            mc.gui.hud.chat.addClientSystemMessage(line)
        }
        if (config.autoShare) Meow.bySelf { mc.player?.connection?.sendCommand("pc $text") }
        if (config.finderTitle) {
            TitleOverlay.show("§d§lHOTSPOT $color${h.perk}", 2_000)
            Sounds.playWarning(dev.ice.utils.Sounds.Alert.HOTSPOT)
        }
    }

    /**
     * From MixinClientPacketListener (game thread): the hotspot edge particles give the radius.
     * true = hide the particle (Fishing QoL -> Hide hotspot particles).
     */
    @JvmStatic
    fun onParticle(packet: ClientboundLevelParticlesPacket): Boolean {
        if (config.hideFireVeil && isFireVeil(packet)) return true
        val hide = Config.data.fishing.hideHotspotParticles
        if (!config.radius.enabled && !hide) return false
        val crimson = SkyBlockData.currentIsland.equals("Crimson Isle", ignoreCase = true)
        val particle = packet.particle()
        val isEdge = if (crimson) {
            particle.type == ParticleTypes.SMOKE && (packet.count() == 5 || packet.count() == 2)
        } else {
            val dust = particle as? DustParticleOptions ?: return false
            val c = dust.color
            Math.abs(c.x() - PINK_R) < 0.02f && Math.abs(c.y() - PINK_G) < 0.02f && Math.abs(c.z() - PINK_B) < 0.02f
        }
        if (!isEdge) return false
        val max = if (crimson || SkyBlockData.currentIsland.equals("Torrhus Canyon", ignoreCase = true)) 5.5 else 4.5
        val (hotspot, dist) = hotspots.values.map { it to Math.hypot(packet.x() - it.x, packet.z() - it.z) }
            .filter { it.second <= max }.minByOrNull { it.second } ?: return false
        val radius = Math.round(dist * 2) / 2.0
        hotspot.radiusCounts[radius] = (hotspot.radiusCounts[radius] ?: 0) + 1
        hotspot.radius = hotspot.radiusCounts.maxByOrNull { it.value }?.key
        // Only particles at a known hotspot are hidden (the Crimson Isle smoke is used elsewhere too)
        return hide
    }

    /** Fire Veil Wand's flames at a hotspot (Backwater Bayou only): within [FIRE_VEIL_RANGE] blocks of one. */
    private fun isFireVeil(packet: ClientboundLevelParticlesPacket): Boolean {
        val type = packet.particle().type
        if (type != ParticleTypes.FLAME && type != ParticleTypes.SMALL_FLAME) return false
        if (!SkyBlockData.currentIsland.equals("Backwater Bayou", ignoreCase = true)) return false
        return hotspots.values.any { Math.hypot(packet.x() - it.x, packet.z() - it.z) <= (it.radius ?: 4.5) + FIRE_VEIL_RANGE }
    }

    /** Blocks past the hotspot edge: you fish standing next to it. */
    private const val FIRE_VEIL_RANGE = 8.0

    /** Hotspot without a found surface: the name tag's height. */
    private fun continueY(h: Hotspot): Double = mc.level?.getEntity(h.standId)?.y ?: 0.0

    override fun onWorldChange() {
        hotspots.clear()
        circles = emptyList()
        waypoints = emptyList()
    }
}
