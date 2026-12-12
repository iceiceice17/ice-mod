package dev.ice.features

import com.google.gson.JsonPrimitive
import com.mojang.serialization.JsonOps
import dev.ice.mixin.WalkAnimationAccessor
import net.minecraft.core.component.DataComponentType
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.Identifier
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityAttachment
import net.minecraft.world.entity.EntitySpawnReason
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.animal.parrot.Parrot
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3
import java.util.UUID

/**
 * Cosmetics -> Custom model: a player listed with "model": "<mob id>" in cosmetics.json is drawn as that vanilla
 * mob. A client-only copy of the mob (never added to the world, never ticked) is kept per player and moved onto
 * the player every frame: position, body / head rotation, walk animation, on-ground state. Optional "variant"
 * (the mob's own variant / color, see cosmetic_models.txt), "baby": true and "scale" (0.1 - 10).
 */
object CosmeticModels {
    private class Model(val key: String, val entity: LivingEntity, val scale: Float)

    private val models = HashMap<UUID, Model>()
    private var level: Level? = null
    /** Model keys that failed (unknown id, not a mob, error while drawing): not retried every frame. */
    private val failed = HashSet<String>()
    private val logger = org.slf4j.LoggerFactory.getLogger("ICE Cosmetics")
    private var nextId = -1_000_000

    /**
     * Drawing [player]'s model threw: that model is turned off until the next world change (a broken model
     * would fail - and build a crash report - every frame, which tanks FPS). Logged once.
     */
    @JvmStatic
    fun onError(player: Entity, error: Throwable) {
        val model = models.remove(player.uuid)
        val key = model?.key ?: Cosmetics.modelSpec(player.uuid)?.key ?: return
        if (failed.add(key)) logger.warn("Custom model '{}' of {} failed, turned off until the next world change", key, player.name.string, error)
    }

    /** Not allowed as a model: huge multi-part bosses and players themselves. */
    private val blocked = setOf<EntityType<*>>(EntityTypes.ENDER_DRAGON, EntityTypes.PLAYER, EntityTypes.MANNEQUIN, EntityTypes.GIANT)

    /** The data component holding each mob's variant / color. */
    private val variantComponents: Map<EntityType<*>, DataComponentType<*>> = mapOf(
        EntityTypes.PARROT to DataComponents.PARROT_VARIANT,
        EntityTypes.WOLF to DataComponents.WOLF_VARIANT,
        EntityTypes.CAT to DataComponents.CAT_VARIANT,
        EntityTypes.FOX to DataComponents.FOX_VARIANT,
        EntityTypes.SALMON to DataComponents.SALMON_SIZE,
        EntityTypes.TROPICAL_FISH to DataComponents.TROPICAL_FISH_PATTERN,
        EntityTypes.MOOSHROOM to DataComponents.MOOSHROOM_VARIANT,
        EntityTypes.RABBIT to DataComponents.RABBIT_VARIANT,
        EntityTypes.PIG to DataComponents.PIG_VARIANT,
        EntityTypes.COW to DataComponents.COW_VARIANT,
        EntityTypes.CHICKEN to DataComponents.CHICKEN_VARIANT,
        EntityTypes.ZOMBIE_NAUTILUS to DataComponents.ZOMBIE_NAUTILUS_VARIANT,
        EntityTypes.FROG to DataComponents.FROG_VARIANT,
        EntityTypes.HORSE to DataComponents.HORSE_VARIANT,
        EntityTypes.LLAMA to DataComponents.LLAMA_VARIANT,
        EntityTypes.TRADER_LLAMA to DataComponents.LLAMA_VARIANT,
        EntityTypes.AXOLOTL to DataComponents.AXOLOTL_VARIANT,
        EntityTypes.SHEEP to DataComponents.SHEEP_COLOR,
        EntityTypes.SHULKER to DataComponents.SHULKER_COLOR,
        EntityTypes.VILLAGER to DataComponents.VILLAGER_VARIANT,
        EntityTypes.ZOMBIE_VILLAGER to DataComponents.VILLAGER_VARIANT,
    )

    /** Old / short parrot names. */
    private val parrotAliases = mapOf("red" to "red_blue", "cyan" to "yellow_blue", "grey" to "gray")

    /** The mob to draw instead of [entity] (a player with a custom model), moved onto it; null = draw normally. */
    @JvmStatic
    fun modelFor(entity: Entity): LivingEntity? {
        if (entity !is Player) return null
        val spec = Cosmetics.modelSpec(entity.uuid) ?: return null
        val world = entity.level()
        if (world !== level) {
            models.clear()
            failed.clear()
            level = world
        }
        val key = spec.key
        var model = models[entity.uuid]
        if (model == null || model.key != key) {
            if (key in failed) return null
            val created = create(world, spec)
            if (created == null) {
                failed += key
                models.remove(entity.uuid)
                return null
            }
            model = Model(key, created, spec.scale)
            models[entity.uuid] = model
        }
        sync(model.entity, entity)
        return model.entity
    }

    /** Name tag position on top of the model (scaled with it). */
    @JvmStatic
    fun nameTagAttachment(model: LivingEntity, partialTick: Float): Vec3? =
        model.attachments.getNullable(EntityAttachment.NAME_TAG, 0, model.getYRot(partialTick))?.scale(model.scale.toDouble())

    private fun create(world: Level, spec: Cosmetics.ModelSpec): LivingEntity? = try {
        val id = Identifier.tryParse(if (':' in spec.model) spec.model else "minecraft:${spec.model}")
        val type = id?.let { BuiltInRegistries.ENTITY_TYPE.getOptional(it).orElse(null) }
        if (type == null || type in blocked) null
        else (type.create(world, EntitySpawnReason.LOAD) as? LivingEntity)?.also { mob ->
            // An id of its own (negative: never a real entity's) - other mods ask every entity for its id while
            // drawing (IQ Addons' glow), and an entity without one throws
            mob.id = nextId--
            (mob as? Mob)?.setNoAi(true)
            if (spec.baby) (mob as? Mob)?.setBaby(true)
            spec.variant?.let { applyVariant(mob, it) }
            if (spec.scale != 1f) mob.getAttribute(Attributes.SCALE)?.baseValue = spec.scale.toDouble()
        }
    } catch (e: Throwable) {
        logger.warn("Custom model '{}' could not be created", spec.key, e)
        null
    }

    @Suppress("UNCHECKED_CAST")
    private fun applyVariant(mob: LivingEntity, variant: String) {
        val type = variantComponents[mob.type] as DataComponentType<Any>? ?: return
        val name = if (mob is Parrot) parrotAliases[variant.lowercase()] ?: variant.lowercase() else variant.lowercase()
        val ops = mob.level().registryAccess().createSerializationContext(JsonOps.INSTANCE)
        val value = type.codecOrThrow().parse(ops, JsonPrimitive(name)).result().orElse(null) ?: return
        mob.setComponent(type, value)
    }

    private fun sync(mob: LivingEntity, player: Player) {
        mob.setOldPosAndRot(Vec3(player.xo, player.yo, player.zo), player.yRotO, player.xRotO)
        mob.setPos(player.x, player.y, player.z)
        mob.setYRot(player.yRot)
        mob.setXRot(player.xRot)
        mob.yBodyRot = player.yBodyRot
        mob.yBodyRotO = player.yBodyRotO
        mob.yHeadRot = player.yHeadRot
        mob.yHeadRotO = player.yHeadRotO
        mob.tickCount = player.tickCount
        mob.setOnGround(player.onGround())
        mob.setInvisible(player.isInvisible)
        val from = player.walkAnimation as WalkAnimationAccessor
        val to = mob.walkAnimation as WalkAnimationAccessor
        to.`ice$setSpeedOld`(from.`ice$getSpeedOld`())
        to.`ice$setSpeed`(from.`ice$getSpeed`())
        to.`ice$setPosition`(from.`ice$getPosition`())
        // A parrot flaps its wings while the player is in the air (normally done by its own tick)
        if (mob is Parrot) {
            val flying = !player.onGround() && !player.isPassenger
            mob.oFlap = mob.flap
            mob.flap = if (flying) player.tickCount * 0.9f else 0f
            mob.oFlapSpeed = mob.flapSpeed
            mob.flapSpeed = if (flying) 1f else 0f
        }
    }
}
