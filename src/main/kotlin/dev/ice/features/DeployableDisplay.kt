package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.DeployableConfig
import dev.ice.config.Position
import dev.ice.data.SkyBlockData
import dev.ice.utils.now
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.ItemStack
import java.util.Base64

/**
 * Misc -> Deployable HUD (port of Wallahi's): time left on the power orbs, lanterns, Umberella, Black Hole
 * (from the "<name> 25s" armor stand within range) and flares (by their head texture, 3 minutes from spawning).
 */
object DeployableDisplay : HudFeature {
    override val label = "Deployable HUD"
    private const val FLARE_LIFETIME = 180_000L

    enum class Type { FLUX, LANTERN, UMBERELLA, BLACK_HOLE, FLARE }

    private class Kind(name: String, val display: String, val range: Int, val type: Type, val tier: Int = 0, val fullShaft: Boolean = false) {
        val pattern = Regex("^" + Regex.escape(name) + " (\\d+)s$")
    }

    private enum class Flare(val display: String, val texture: String) {
        SOS("§5SOS Flare", "c0062cc98ebda72a6a4b89783adcef2815b483a01d73ea87b3df76072a89d13b"),
        ALERT("§9Alert Flare", "9d2bf9864720d87fd06b84efa80b795c48ed539b16523c3b1f1990b40c003f6b"),
        WARNING("§aWarning Flare", "22e2bf6c1ec330247927ba63479e5872ac66b06903c86c82b52dac9f1c971458"),
    }

    private class Active(val display: String, val type: Type, val tier: Int, val order: Int, var expires: Long)

    private val kinds = listOf(
        Kind("Radiant", "§aRadiant", 18, Type.FLUX, 1),
        Kind("Mana Flux", "§9Mana Flux", 18, Type.FLUX, 2),
        Kind("Overflux", "§5Overflux", 18, Type.FLUX, 3),
        Kind("Plasmaflux", "§d§lPlasmaflux", 20, Type.FLUX, 4),
        Kind("Dwarven Lantern", "§fDwarven Lantern", 30, Type.LANTERN, 1),
        Kind("Mithril Lantern", "§aMithril Lantern", 30, Type.LANTERN, 2),
        Kind("Titanium Lantern", "§9Titanium Lantern", 30, Type.LANTERN, 3),
        Kind("Glacite Lantern", "§5Glacite Lantern", 30, Type.LANTERN, 4, true),
        Kind("Will-o'-wisp", "§6§lWill-o'-wisp", 30, Type.LANTERN, 5, true),
        Kind("Black Hole", "§5Black Hole", 20, Type.BLACK_HOLE),
        Kind("Umberella", "§9Umberella", 30, Type.UMBERELLA),
        Kind("Umbrella", "§9Umberella", 30, Type.UMBERELLA),
    )

    private val active = HashMap<Int, Active>()
    /** Flare type per armor stand id (the head texture is decoded once per stand, not every scan). */
    private val flareCache = HashMap<Int, Flare?>()

    @Volatile
    private var cached: List<HudLine> = emptyList()

    private val config get() = Config.misc.deployable
    override val position: Position get() = config.position
    override val defaultPosition: Position get() = DeployableConfig.DEFAULT_POSITION

    override fun isEnabled() = config.enabled
    override fun shownInEditor() = config.enabled
    override fun lines(): List<HudLine> = if (config.enabled) cached else emptyList()

    override fun previewLines() = listOf(
        HudLine("§d§lPlasmaflux §e1m 12s"),
        HudLine("§5Glacite Lantern §e45s"),
        HudLine("§9Umberella §e2m 3s"),
        HudLine("§5SOS Flare §e1m 40s"),
    )

    override fun onWorldChange() {
        active.clear()
        flareCache.clear()
        cached = emptyList()
    }

    override fun onTick(ticks: Int) {
        if (!config.enabled) {
            if (cached.isNotEmpty()) cached = emptyList()
            if (active.isNotEmpty()) active.clear()
            return
        }
        if (ticks % 5 != 0) return
        runCatching { scan() }
        cached = buildLines()
    }

    private fun wanted(type: Type) = when (type) {
        Type.FLUX -> config.showFlux
        Type.LANTERN -> config.showLanterns
        Type.UMBERELLA -> config.showUmbrella
        Type.BLACK_HOLE -> config.showBlackHole
        Type.FLARE -> config.showFlares
    }

    private fun scan() {
        val level = mc.level
        val player = mc.player
        if (level == null || player == null) {
            active.clear()
            return
        }
        val time = now()
        val inShaft = runCatching { MineshaftCorpseAnnounce.inMineshaft() }.getOrDefault(false)
        val seen = HashSet<Int>()
        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || entity.isRemoved) continue
            if (entity.distanceToSqr(player) > 4096.0) continue
            val matched = matchName(entity, inShaft, player.distanceTo(entity).toDouble())
            if (matched != null) {
                seen += entity.id
                val previous = active[entity.id]
                if (previous != null && previous.display == matched.display && previous.expires > matched.expires) matched.expires = previous.expires
                active[entity.id] = matched
                continue
            }
            if (!config.showFlares) continue
            val flare = flareCache.getOrPut(entity.id) { flareOf(entity.getItemBySlot(EquipmentSlot.HEAD)) } ?: continue
            seen += entity.id
            val left = FLARE_LIFETIME - entity.tickCount * 50L
            if (left <= 0) continue
            val expires = maxOf(time + left, active[entity.id]?.expires ?: 0L)
            active[entity.id] = Active(flare.display, Type.FLARE, 0, kinds.size + flare.ordinal, expires)
        }
        active.keys.retainAll(seen)
        if (flareCache.size > 256) flareCache.clear()
        active.entries.removeIf { it.value.expires <= time }
    }

    private fun matchName(stand: ArmorStand, inShaft: Boolean, distance: Double): Active? {
        val raw = stand.customName?.string ?: return null
        val name = SkyBlockData.stripColor(raw).replace('’', '\'').replace('‘', '\'').replace(' ', ' ').trim()
        if (name.isEmpty()) return null
        for ((index, kind) in kinds.withIndex()) {
            if (!wanted(kind.type)) continue
            val match = kind.pattern.find(name) ?: continue
            val seconds = match.groupValues[1].toIntOrNull() ?: continue
            // Out of its range the buff doesn't reach you (Glacite Lantern / Will-o'-wisp cover the whole Mineshaft)
            if (!(kind.fullShaft && inShaft) && distance > kind.range) return null
            return Active(kind.display, kind.type, kind.tier, index, now() + seconds * 1000L)
        }
        return null
    }

    private fun flareOf(stack: ItemStack): Flare? {
        if (stack.isEmpty) return null
        val texture = runCatching {
            stack.get(DataComponents.PROFILE)?.partialProfile()?.properties()?.get("textures")?.firstOrNull()?.value()
        }.getOrNull() ?: return null
        val json = runCatching { String(Base64.getDecoder().decode(texture), Charsets.UTF_8) }.getOrNull() ?: return null
        return Flare.entries.firstOrNull { json.contains(it.texture) }
    }

    private fun buildLines(): List<HudLine> {
        val time = now()
        val shown = active.values.filter { it.expires > time && wanted(it.type) }
        val best = HashMap<Type, Int>()
        if (config.highestTierOnly) {
            for (e in shown) if (e.type == Type.FLUX || e.type == Type.LANTERN) best[e.type] = maxOf(best[e.type] ?: Int.MIN_VALUE, e.tier)
        }
        return shown
            .filter { !config.highestTierOnly || (it.type != Type.FLUX && it.type != Type.LANTERN) || it.tier >= (best[it.type] ?: 0) }
            .sortedBy { it.order }
            .map { HudLine(it.display + " §e" + format(it.expires - time)) }
    }

    private fun format(millis: Long): String {
        val total = ((millis + 999) / 1000).coerceAtLeast(0).toInt()
        return if (total >= 60) "${total / 60}m ${total % 60}s" else "${total}s"
    }
}
