package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HitboxSetting
import dev.ice.data.SkyBlockData
import net.minecraft.world.entity.monster.Shulker
import net.minecraft.world.phys.AABB

/**
 * Safari / Hunting -> Hideon highlight (like SkyHanni HideonleafHighlighter / HideonsunHighlighter):
 * Hideons are shulkers without a name tag, so they are found by the mob type:
 *  - Galatea (Moonglade Marsh): any shulker = Hideonleaf;
 *  - Torrhus Canyon: any shulker = Hideonsun;
 *  - Safari: any shulker (Hideonfloor / Hideonwall), and a moving one (an item display of a green / purple
 *    shulker box).
 * Shulkers within [RANGE] blocks, at most [MAX] nearest, looked for every 5 ticks; the box is a bit bigger than the
 * shulker, so a Hideon sitting flush with a wall still shows. Depth tested: only while you can see it.
 * The island is the last known one while the tab list blinks (no flicker).
 */
object HideonHighlight : Listener {
    private const val RANGE = 96.0
    private const val MAX = 24

    /** Grown a little: the shell sits flush with blocks (Hideonwall) and the box hid inside them. */
    private const val GROW = 0.05

    @Volatile
    var boxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList()
        private set

    /** The setting that applies where you are (null = off here). */
    private fun current(): HitboxSetting? {
        val island = SkyBlockData.stableIsland ?: return null
        val safari = Config.data.safari
        val hunting = Config.data.hunting
        return when {
            safari.hideon.enabled && island.equals("Safari", ignoreCase = true) -> safari.hideon
            hunting.hideon.enabled && (island.equals("Moonglade Marsh", ignoreCase = true) || island.equals("Torrhus Canyon", ignoreCase = true)) ->
                hunting.hideon
            else -> null
        }
    }

    private fun box(s: Shulker): AABB = s.boundingBox.inflate(GROW)

    /** While a Hideonfloor / Hideonwall moves it's an item display of a green / purple shulker box (Safari only). */
    private fun movingHideon(e: net.minecraft.world.entity.Entity): Boolean {
        if (e !is net.minecraft.world.entity.Display.ItemDisplay) return false
        val stack = runCatching { e.itemRenderState()?.itemStack() }.getOrNull() ?: return false
        if (stack.isEmpty) return false
        val path = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.item).path
        return path == "green_shulker_box" || path == "purple_shulker_box"
    }

    private fun displayBox(d: net.minecraft.world.entity.Entity) = AABB(d.x - 0.5 - GROW, d.y - 0.5 - GROW, d.z - 0.5 - GROW, d.x + 0.5 + GROW, d.y + 0.5 + GROW, d.z + 0.5 + GROW)

    override fun onTick(ticks: Int) {
        val setting = current() ?: run { clear(); return }
        if (ticks % 5 != 0) return
        val level = mc.level ?: return
        val player = mc.player ?: return
        val shulkers = level.getEntitiesOfClass(Shulker::class.java, player.boundingBox.inflate(RANGE)) { !it.isRemoved }
            .let { list -> if (list.size <= MAX) list else list.sortedBy { it.distanceToSqr(player) }.take(MAX) }
        val inSafari = SkyBlockData.stableIsland.equals("Safari", true)
        val moving: List<net.minecraft.world.entity.Entity> = if (!inSafari) emptyList() else
            level.getEntities(player, player.boundingBox.inflate(RANGE)) { !it.isRemoved && movingHideon(it) }
        boxes = shulkers.map { box(it) to { setting } } + moving.map { displayBox(it) to { setting } }
    }

    private fun clear() {
        if (boxes.isNotEmpty()) boxes = emptyList()
    }

    override fun onWorldChange() {
        boxes = emptyList()
    }
}
