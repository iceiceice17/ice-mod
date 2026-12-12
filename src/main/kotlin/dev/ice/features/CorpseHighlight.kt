package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.config.HitboxSetting
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.AABB

/**
 * Mining -> Corpse Highlight: Lapis, Tungsten and Umber corpses in the Glacite Mineshaft (armor stands with the corpse
 * helmet, like SkyHanni CorpseFinder) get a box (depth tested: only while you can see them), Vanguard not. A corpse is dropped after
 * its "<TYPE> CORPSE LOOT!" message (the nearest one of that type, like SkyHanni's "opened" corpses).
 * Visual only.
 */
object CorpseHighlight : Listener {
    private val config get() = Config.mining.corpseHighlight

    /** Corpse helmet (SkyBlock id) -> type; Vanguard left out on purpose. */
    private val helmets = mapOf(
        "LAPIS_ARMOR_HELMET" to "Lapis", "MINERAL_HELMET" to "Tungsten", "ARMOR_OF_YOG_HELMET" to "Umber",
    )

    /** Color of a corpse type (settings, chroma included). */
    fun colorOf(type: String): Int = when (type) {
        "Lapis" -> config.lapisColor.current()
        "Tungsten" -> config.tungstenColor.current()
        "Umber" -> config.umberColor.current()
        else -> -1
    }

    class Corpse(val stand: ArmorStand, val type: String) {
        val color get() = colorOf(type)
    }

    private val corpses = HashMap<Int, Corpse>()
    private val looted = HashSet<Int>()

    /** Corpses to draw (read by HitboxRenderer every frame). */
    @Volatile
    var shown: List<Corpse> = emptyList()
        private set

    /** Boxes for HitboxRenderer (depth tested). */
    @Volatile
    var boxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList()
        private set

    private fun inMineshaft() = MineshaftCorpseAnnounce.inMineshaft()

    override fun onTick(ticks: Int) {
        // Looked at twice a second; what was found stays drawn in between
        if (ticks % 10 != 0) return
        if (!config.enabled || !inMineshaft()) {
            if (shown.isNotEmpty()) clear()
            return
        }
        val level = mc.level ?: return
        for (entity in level.entitiesForRendering()) {
            if (entity !is ArmorStand || entity.id in corpses) continue
            val helmet = runCatching { entity.getItemBySlot(EquipmentSlot.HEAD) }.getOrNull() ?: continue
            val type = helmets[SkyBlockData.skyBlockId(helmet)] ?: continue
            corpses[entity.id] = Corpse(entity, type)
        }
        corpses.values.removeIf { it.stand.isRemoved }
        update()
    }

    private fun update() {
        val list = corpses.values.filter { it.stand.id !in looted && !it.stand.isRemoved }
        shown = list
        val style = config.style
        boxes = list.map { c ->
            val setting = HitboxSetting(c.color).also { it.enabled = true; it.style = style; it.thickness = 1.5 }
            box(c) to { setting }
        }
    }

    /** "  LAPIS CORPSE LOOT!" (CorpseProfitTracker startPattern): the nearest corpse of that type is done. */
    private val lootPattern = Regex("^\\s*(LAPIS|TUNGSTEN|UMBER|VANGUARD) CORPSE LOOT!\\s*$")

    override fun onChat(message: String) {
        val m = lootPattern.matchEntire(message) ?: return
        val type = m.groupValues[1].lowercase().replaceFirstChar(Char::uppercase)
        val player = mc.player ?: return
        val nearest = corpses.values.filter { it.type == type && it.stand.id !in looted }
            .minByOrNull { it.stand.distanceToSqr(player) } ?: return
        if (nearest.stand.distanceToSqr(player) > 10.0 * 10.0) return
        looted += nearest.stand.id
        update()
    }

    /** Side of the box (blocks). */
    private const val SIZE = 1.0

    /**
     * The corpse's box: a cube on the ground, centered on the armor stand (its own box is a tall thin
     * 0.5 x 2 column, odd for a corpse lying on the floor).
     */
    fun box(corpse: Corpse): AABB {
        val s = corpse.stand
        // The armor stand's own hitbox (where it is drawn this frame)
        if (config.armorStandBox) return dev.ice.render.HitboxRenderer.interpolatedBox(s)
        val half = SIZE / 2
        return AABB(s.x - half, s.y, s.z - half, s.x + half, s.y + SIZE, s.z + half)
    }

    private fun clear() {
        shown = emptyList()
        boxes = emptyList()
    }

    override fun onWorldChange() {
        corpses.clear()
        looted.clear()
        clear()
    }
}
