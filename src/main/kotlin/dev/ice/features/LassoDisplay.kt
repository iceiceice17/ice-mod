package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.LassoConfig
import dev.ice.config.Position
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Sounds
import dev.ice.utils.now
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Leashable
import net.minecraft.world.entity.decoration.ArmorStand

/**
 * Hunting -> Lasso Display + Lasso Alert (alert = Wallahi's Lasso Reel Alert).
 * Display: the mob on your lasso, how far it is, how long it's been held, and "REEL!" when it's time.
 * Alert: a title and / or a sound when the "REEL!" stand appears over your mob.
 */
object LassoDisplay : HudFeature {
    override val label = "Lasso Display"
    private const val REACH_SQ = 24.0 * 24.0

    private var reelShowing = false
    private var lastAlertAt = 0L
    private var heldId = -1
    private var heldSince = 0L

    @Volatile
    private var cached: List<HudLine> = emptyList()

    private val config get() = Config.data.lasso
    override val position: Position get() = config.position
    override val defaultPosition: Position get() = LassoConfig.DEFAULT_POSITION
    /** Hunting islands only: Galatea (Moonglade Marsh) and Torrhus Canyon. */
    private fun onHuntingIsland(): Boolean {
        val island = SkyBlockData.currentIsland ?: return false
        return island.equals("Galatea", true) || island.equals("Moonglade Marsh", true) || island.equals("Torrhus Canyon", true)
    }

    override fun isEnabled() = config.display && onHuntingIsland()
    override fun shownInEditor() = config.display
    override fun lines(): List<HudLine> = if (isEnabled()) cached else emptyList()

    override fun previewLines() = listOf(
        HudLine("§6Lasso: §fMochibear §78m §8(6s)"),
        HudLine("§a§lREEL!"),
    )

    override fun onWorldChange() {
        reelShowing = false
        heldId = -1
        cached = emptyList()
    }

    override fun onTick(ticks: Int) {
        if (!config.display && !config.alert) {
            if (cached.isNotEmpty()) cached = emptyList()
            return
        }
        val level = mc.level
        val player = mc.player
        if (level == null || player == null) return
        // Every tick only with a lasso in hand (reeling needs it); otherwise twice a second
        val holding = SkyBlockData.skyBlockId(player.mainHandItem)?.contains("LASSO") == true
        if (!holding && ticks % 10 != 0) return
        var reel: ArmorStand? = null
        val leashed = ArrayList<Entity>()
        for (e in level.entitiesForRendering()) {
            if (e.isRemoved) continue
            if (e is ArmorStand) {
                if (reel == null && e.distanceToSqr(player) <= REACH_SQ && isReel(e)) reel = e
                continue
            }
            if (e is Leashable && e.leashHolder === player) leashed += e
        }
        val mob = leashed.minByOrNull { it.distanceToSqr(player) }
        // The REEL! stand belongs to us if it is over our mob (or right next to us)
        val ours = reel?.takeIf { r -> leashed.any { near(it, r) } || r.distanceToSqr(player) <= 16.0 }
        if (mob == null) heldId = -1 else if (mob.id != heldId) { heldId = mob.id; heldSince = now() }

        if (ours != null && !reelShowing) {
            reelShowing = true
            if (config.alert && now() - lastAlertAt > 200) {
                lastAlertAt = now()
                if (config.notification) TitleOverlay.show("§lREEL!", 900L, argb = config.color.current())
                if (config.sound) Sounds.playWarning(dev.ice.utils.Sounds.Alert.LASSO)
            }
        } else if (ours == null) reelShowing = false

        if (!config.display) return
        cached = if (mob == null && ours == null) emptyList() else buildList {
            if (mob != null) {
                val name = nameOf(mob, level.entitiesForRendering())
                val dist = player.distanceTo(mob).toInt()
                val held = (now() - heldSince) / 1000
                add(HudLine("§6Lasso: §f$name §7${dist}m §8(${held}s)"))
            }
            add(if (ours != null) HudLine("§a§lREEL!") else HudLine("§7Wait..."))
        }
    }

    private fun near(mob: Entity, stand: ArmorStand): Boolean {
        val dx = stand.x - mob.x
        val dz = stand.z - mob.z
        val dy = stand.y - mob.y
        return dx * dx + dz * dz <= 9.0 && dy in -0.5..4.0
    }

    private fun isReel(stand: ArmorStand): Boolean {
        val text = SkyBlockData.stripColor(stand.customName?.string ?: return false).trim()
        return text.equals("REEL", true) || text.equals("REEL!", true)
    }

    /** Name tag over the mob (Hypixel puts it on an armor stand), else the mob type. */
    private fun nameOf(mob: Entity, entities: Iterable<Entity>): String {
        var best: String? = null
        var bestDy = Double.MAX_VALUE
        for (e in entities) {
            if (e !is ArmorStand || e.isRemoved) continue
            val raw = e.customName?.string ?: continue
            val text = SkyBlockData.stripColor(raw).trim()
            if (text.isEmpty() || text.equals("REEL", true) || text.equals("REEL!", true)) continue
            val dx = e.x - mob.x
            val dz = e.z - mob.z
            val dy = e.y - mob.y
            if (dx * dx + dz * dz > 2.25 || dy < 0 || dy > 4.0) continue
            if (dy < bestDy) { bestDy = dy; best = text }
        }
        return (best ?: mob.type.description.string).take(32)
    }
}
