package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * Misc -> Hide nametags through walls (port of Wallahi's NametagOcclusion): a name tag (mobs and their name
 * armor stands, not players) isn't drawn while a block is between it and the camera. One raycast per entity
 * every 150 ms (cached), so it stays cheap.
 */
object NametagOcclusion : Listener {
    private class Entry(val blocked: Boolean, val at: Long)

    private val cache = HashMap<Int, Entry>()

    @JvmStatic
    fun shouldHide(entity: Entity): Boolean {
        if (!Config.misc.hideNametagsThroughWalls) return false
        if (entity is Player) return false
        val now = System.currentTimeMillis()
        cache[entity.id]?.let { if (now - it.at < 150L) return it.blocked }
        val blocked = runCatching { blocked(entity) }.getOrDefault(false)
        if (cache.size > 512) cache.entries.removeIf { now - it.value.at > 5000L }
        cache[entity.id] = Entry(blocked, now)
        return blocked
    }

    private fun blocked(entity: Entity): Boolean {
        val level = mc.level ?: return false
        val camera = mc.gameRenderer.mainCamera().position()
        val target = Vec3(entity.x, entity.y + entity.bbHeight * 0.9, entity.z)
        val distance = camera.distanceTo(target)
        if (distance < 2.0) return false
        val hit = level.clip(ClipContext(camera, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity))
        if (hit.type == HitResult.Type.MISS) return false
        return hit.location.distanceTo(camera) < distance - 0.75
    }

    override fun onWorldChange() {
        cache.clear()
    }
}
