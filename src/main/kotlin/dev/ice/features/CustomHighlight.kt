package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HighlightRule
import dev.ice.config.HighlightType
import dev.ice.config.HitboxSetting
import dev.ice.config.HitboxStyle
import dev.ice.data.SkyBlockData
import dev.ice.render.HighlightTarget
import dev.ice.utils.Sounds
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.phys.AABB

/**
 * Custom Highlight: your own rules (Config.data.customHighlight). Each enabled rule for this island boxes what it
 * matches (depth tested: only while you can see it), with a sound when a new one appears.
 *  - Name or hologram text: a name tag containing the text (and the max HP in it, if set) -> the mob under it
 *    (or the tag itself when nothing is under it, e.g. an NPC hologram); players by their name;
 *  - Minecraft mob species: the entity type ("zombie");
 *  - Mounted mob and rider: both of a riding pair (optionally one of them matching the text by name or type);
 *  - Wearing a helmet / chestplate / leggings / boots, holding an item: the item's name or id contains the text;
 *  - Particle effect: a small box where such particles come from (for 1.5 s after the last one).
 * Looked for every 5 ticks, at most [MAX_PER_RULE] nearest per rule (every box costs some FPS).
 */
object CustomHighlight : Listener {
    private const val MAX_PER_RULE = 48
    private const val PARTICLE_MS = 1_500L

    @Volatile
    var targets: List<HighlightTarget> = emptyList()
        private set

    /** Particle spots (depth tested): box + its rule's look. */
    @Volatile
    var blockBoxes: List<Pair<AABB, () -> HitboxSetting>> = emptyList()
        private set

    /** Color, style and thickness read from the rule every frame (chroma, live changes). */
    private class Target(override val entity: Entity, private val rule: HighlightRule, private val tag: Boolean) : HighlightTarget {
        override val color: Int get() = rule.colorSetting.current()
        override val scale = 1.0
        override val thickness: Double get() = rule.thickness * 1.5
        override val style: HitboxStyle get() = rule.style
        // A name tag alone (hologram): a box around its text instead of the tiny marker
        override fun box(entityBox: AABB): AABB = if (tag) AABB(entity.x - 0.4, entity.y + 1.6, entity.z - 0.4, entity.x + 0.4, entity.y + 2.2, entity.z + 0.4) else entityBox
    }

    /** Entities each rule matched last time (sound only for new ones). */
    private val seen = HashMap<HighlightRule, Set<Int>>()

    private class Spot(val x: Double, val y: Double, val z: Double, var at: Long)

    private val spots = HashMap<HighlightRule, HashMap<Long, Spot>>()

    private fun rules() = Config.data.customHighlight.rules

    private fun active(island: String?): List<HighlightRule> = rules().filter { rule ->
        rule.enabled && (rule.islands.isEmpty() || (island != null && rule.islands.any { it.equals(island, ignoreCase = true) })) &&
            (rule.type == HighlightType.MOUNTED || rule.text.isNotBlank())
    }

    override fun onTick(ticks: Int) {
        if (ticks % 5 != 0) return
        val rules = active(SkyBlockData.stableIsland)
        if (rules.isEmpty()) {
            clear()
            return
        }
        val level = mc.level ?: return
        val self = mc.player ?: return
        // Nearest first: the per-rule limit keeps the ones around you, not random far ones
        // Distance computed once per entity (sortedBy would compute it on every comparison)
        val entities = level.entitiesForRendering().filter { it !== self && !it.isRemoved }
            .map { it to it.distanceToSqr(self) }.sortedBy { it.second }.map { it.first }

        val newTargets = ArrayList<HighlightTarget>()
        val newBlocks = ArrayList<Pair<AABB, () -> HitboxSetting>>()
        var playSound: String? = null
        val now = System.currentTimeMillis()

        for (rule in rules) {
            val boxStyle = rule.style
            if (rule.type == HighlightType.PARTICLE) {
                val map = spots[rule] ?: continue
                map.values.removeIf { now - it.at > PARTICLE_MS }
                val setting = HitboxSetting().also { it.color = rule.colorSetting; it.style = boxStyle; it.thickness = rule.thickness * 1.5 }
                for (spot in map.values.take(MAX_PER_RULE)) {
                    val box = AABB(spot.x - 0.3, spot.y - 0.3, spot.z - 0.3, spot.x + 0.3, spot.y + 0.3, spot.z + 0.3)
                    newBlocks += box to { setting }
                }
                continue
            }
            val found = LinkedHashMap<Int, Pair<Entity, Boolean>>()
            match(rule, entities, found)
            val ids = found.keys.toSet()
            if (rule.sound && (ids - seen[rule].orEmpty()).isNotEmpty() && playSound == null) playSound = rule.soundId
            seen[rule] = ids
            for ((entity, tag) in found.values) newTargets += Target(entity, rule, tag)
        }
        seen.keys.retainAll(rules.toSet())
        spots.keys.retainAll(rules.filter { it.type == HighlightType.PARTICLE }.toSet())
        targets = newTargets
        blockBoxes = newBlocks
        playSound?.let { Sounds.play(it) }
    }

    /** What [rule] matches in [entities] -> [found] (id -> entity, whether it's a lone name tag). */
    private fun match(rule: HighlightRule, entities: List<Entity>, found: LinkedHashMap<Int, Pair<Entity, Boolean>>) {
        val text = rule.text.trim().lowercase()
        fun add(e: Entity, tag: Boolean = false) {
            if (found.size < MAX_PER_RULE) found.putIfAbsent(e.id, e to tag)
        }
        when (rule.type) {
            HighlightType.NAME -> {
                val maxHp = parseNumber(rule.maxHp)
                for (e in entities) {
                    if (found.size >= MAX_PER_RULE) break
                    val name = when {
                        e.hasCustomName() -> SkyBlockData.stripColor(e.customName!!.string)
                        e is Player -> e.gameProfile.name()
                        else -> continue
                    }
                    if (!name.lowercase().contains(text)) continue
                    if (maxHp != null) {
                        val max = hpMax.find(name)?.groupValues?.get(1)?.let { parseNumber(it) } ?: continue
                        if (kotlin.math.abs(max - maxHp) > maxHp * 0.005) continue
                    }
                    if (e is ArmorStand) {
                        // The mob under its name tag; nothing there = a hologram, boxed itself
                        val mob = mobUnder(e, entities)
                        if (mob != null) add(mob) else add(e, tag = true)
                    } else {
                        add(e)
                    }
                }
            }
            HighlightType.SPECIES -> {
                val wanted = text.replace(' ', '_')
                for (e in entities) {
                    if (found.size >= MAX_PER_RULE) break
                    if (BuiltInRegistries.ENTITY_TYPE.getKey(e.type).path.contains(wanted)) add(e)
                }
            }
            HighlightType.MOUNTED -> {
                for (e in entities) {
                    if (found.size >= MAX_PER_RULE) break
                    val vehicle = e.vehicle ?: continue
                    if (vehicle === mc.player || e is Player && e === mc.player) continue
                    if (text.isNotEmpty() && !describes(e, text) && !describes(vehicle, text)) continue
                    add(e)
                    add(vehicle)
                }
            }
            HighlightType.HELMET, HighlightType.CHESTPLATE, HighlightType.LEGGINGS, HighlightType.BOOTS, HighlightType.HOLDING -> {
                val slot = when (rule.type) {
                    HighlightType.HELMET -> EquipmentSlot.HEAD
                    HighlightType.CHESTPLATE -> EquipmentSlot.CHEST
                    HighlightType.LEGGINGS -> EquipmentSlot.LEGS
                    HighlightType.BOOTS -> EquipmentSlot.FEET
                    else -> EquipmentSlot.MAINHAND
                }
                for (e in entities) {
                    if (found.size >= MAX_PER_RULE) break
                    if (e !is LivingEntity) continue
                    val stack = e.getItemBySlot(slot)
                    if (stack.isEmpty || !itemMatches(stack, text)) continue
                    // SkyBlock mobs' heads / armor are often on an armor stand: box the mob under it if any
                    if (e is ArmorStand) add(mobUnder(e, entities) ?: e) else add(e)
                }
            }
            HighlightType.PARTICLE -> Unit
        }
    }

    private val hpMax = Regex("[\\d.,]+[kKmMbB]?/([\\d.,]+[kKmMbB]?)❤")

    /** "100M" / "1.5k" / "2,500" -> number; blank or wrong = null. */
    private fun parseNumber(text: String): Double? {
        val t = text.trim().replace(",", "")
        if (t.isEmpty()) return null
        val mult = when (t.last().lowercaseChar()) {
            'k' -> 1e3
            'm' -> 1e6
            'b' -> 1e9
            else -> 1.0
        }
        val digits = if (mult == 1.0) t else t.dropLast(1)
        return digits.toDoubleOrNull()?.times(mult)
    }

    /** The nearest mob right under a name tag (within 1.5 blocks sideways, up to 4 below). */
    private fun mobUnder(stand: ArmorStand, entities: List<Entity>): Entity? = entities.asSequence()
        .filter { it is LivingEntity && it !is ArmorStand && it !== mc.player }
        .filter { kotlin.math.abs(it.x - stand.x) <= 1.5 && kotlin.math.abs(it.z - stand.z) <= 1.5 && it.y <= stand.y + 0.5 && it.y >= stand.y - 4.0 }
        .minByOrNull { (it.x - stand.x) * (it.x - stand.x) + (it.z - stand.z) * (it.z - stand.z) + (stand.y - it.y) * (stand.y - it.y) }

    private fun describes(e: Entity, text: String): Boolean {
        if (BuiltInRegistries.ENTITY_TYPE.getKey(e.type).path.contains(text.replace(' ', '_'))) return true
        val name = if (e.hasCustomName()) e.customName!!.string else e.name.string
        return SkyBlockData.stripColor(name).lowercase().contains(text)
    }

    private fun itemMatches(stack: ItemStack, text: String): Boolean {
        if (SkyBlockData.stripColor(stack.hoverName.string).lowercase().contains(text)) return true
        if (BuiltInRegistries.ITEM.getKey(stack.item).path.contains(text.replace(' ', '_'))) return true
        return runCatching { SkyBlockData.skyBlockId(stack) }.getOrNull()?.lowercase()?.contains(text.replace(' ', '_')) == true
    }

    /** Particle packets (game thread): spots for the Particle effect rules. */
    @JvmStatic
    fun onParticle(packet: ClientboundLevelParticlesPacket) {
        val rules = rules()
        if (rules.none { it.enabled && it.type == HighlightType.PARTICLE }) return
        val island = SkyBlockData.stableIsland
        val id = BuiltInRegistries.PARTICLE_TYPE.getKey(packet.particle().type)?.path ?: return
        val now = System.currentTimeMillis()
        for (rule in rules) {
            if (!rule.enabled || rule.type != HighlightType.PARTICLE || rule.text.isBlank()) continue
            if (rule.islands.isNotEmpty() && (island == null || rule.islands.none { it.equals(island, ignoreCase = true) })) continue
            if (!id.contains(rule.text.trim().lowercase().replace(' ', '_'))) continue
            val map = spots.getOrPut(rule) { HashMap() }
            // One spot per half block
            val key = (Math.floorDiv((packet.x() * 2).toLong(), 1L) and 0x1FFFFF) or
                ((Math.floorDiv((packet.y() * 2).toLong(), 1L) and 0x1FFFFF) shl 21) or
                ((Math.floorDiv((packet.z() * 2).toLong(), 1L) and 0x1FFFFF) shl 42)
            val spot = map[key]
            if (spot != null) spot.at = now
            else if (map.size < MAX_PER_RULE * 4) map[key] = Spot(packet.x(), packet.y(), packet.z(), now)
        }
    }

    private fun clear() {
        if (targets.isNotEmpty()) targets = emptyList()
        if (blockBoxes.isNotEmpty()) blockBoxes = emptyList()
        seen.clear()
        spots.clear()
    }

    override fun onWorldChange() {
        targets = emptyList()
        blockBoxes = emptyList()
        seen.clear()
        spots.clear()
    }
}
