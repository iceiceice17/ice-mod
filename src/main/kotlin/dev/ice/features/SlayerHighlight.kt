package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.HitboxSetting
import dev.ice.config.SlayerBossSettings
import dev.ice.config.SlayerHighlightConfig
import dev.ice.data.SkyBlockData
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player

/**
 * Хитбокс своего слеер-босса и слеер-мини-боссов.
 *
 * Распознавание — как в SkyHanni (MobFilter / SlayerType / SlayerMiniBossType):
 *  - свой босс: табличка "<ник>'s SLAYER BOSS" (старый формат "Spawned by: <ник>") рядом с мобом;
 *  - мини-боссы: имя на табличке ("Revenant Sycophant", "Voidling Devotee", ...).
 * Табличка — невидимая стойка для брони над мобом; сам моб — ближайший LivingEntity под ней.
 *
 * Только чтение сущностей, которые сервер и так прислал клиенту; ничего не отправляется.
 * Отрисовка — HitboxRenderer (с проверкой глубины, за блоками не видно).
 */
object SlayerHighlight {
    private val config: SlayerHighlightConfig get() = Config.slayer.highlight

    enum class Slayer(val bossNames: List<String>, val miniBosses: List<String>) {
        REVENANT(
            listOf("Revenant Horror", "Atoned Horror"),
            listOf("Revenant Sycophant", "Revenant Champion", "Deformed Revenant", "Atoned Champion", "Atoned Revenant"),
        ),
        TARANTULA(
            listOf("Tarantula Broodfather", "Conjoined Brood"),
            listOf("Tarantula Vermin", "Tarantula Beast", "Mutant Tarantula", "Primordial Jockey", "Primordial Viscount"),
        ),
        SVEN(listOf("Sven Packmaster", "Packmaster Soul"), listOf("Pack Enforcer", "Sven Follower", "Sven Alpha", "Follower Soul", "Primal Soul")),
        VOIDGLOOM(listOf("Voidgloom Seraph"), listOf("Voidling Devotee", "Voidling Radical", "Voidcrazed Maniac")),
        INFERNO(listOf("Inferno Demonlord"), listOf("Flare Demon", "Kindleheart Demon", "Burningsoul Demon")),
        VAMPIRE(listOf("Bloodfiend", "Riftstalker Bloodfiend"), emptyList()),
    }

    private val slayers get() = Config.slayer.slayers

    private fun Slayer.settings(): SlayerBossSettings = when (this) {
        Slayer.REVENANT -> slayers.revenant
        Slayer.TARANTULA -> slayers.tarantula
        Slayer.SVEN -> slayers.sven
        Slayer.VOIDGLOOM -> slayers.voidgloom
        Slayer.INFERNO -> slayers.inferno
        Slayer.VAMPIRE -> slayers.vampire
    }

    /** "Ernor's SLAYER BOSS" (MobFilter.summonOwnerPattern) и старый "Spawned by: Ernor". */
    private val ownerPatterns = listOf(
        Regex("(\\w+)'s? SLAYER BOSS"),
        Regex("Spawned by: (\\w+)"),
    )

    private const val SCAN_RADIUS = 48.0
    private const val NAMETAG_SEARCH_XZ = 1.6
    private const val NAMETAG_SEARCH_BELOW = 4.0

    /** Color and size are read from the settings every frame (chroma, live changes). */
    class Target(
        override val entity: Entity,
        private val stand: ArmorStand? = null,
        /** Size / style / thickness (and the color unless [colorOverride] gives one). */
        private val setting: () -> HitboxSetting,
        /** Attunement color instead of the custom color. */
        private val colorOverride: (() -> Int)? = null,
    ) : dev.ice.render.HighlightTarget {
        override val color: Int get() = colorOverride?.invoke() ?: setting().color.current()
        override val scale: Double get() = setting().scale.coerceIn(1.0, 2.0)
        override val style get() = setting().style
        override val thickness get() = setting().thickness

        /**
         * Drawn only while the mob is still there and still under its nametag: when a boss teleports
         * (Voidgloom) or turns into something else (Demonlord), the old box disappears at once
         * instead of staying on the ground until the next scan.
         */
        override val valid: Boolean
            get() {
                if (entity.isRemoved || !entity.isAlive) return false
                if (entity.id in hiddenEntities) return false
                if (entity !is ArmorStand && entity.isInvisible) return false
                val s = stand ?: return true
                if (s.isRemoved) return false
                val dx = entity.x - s.x
                val dz = entity.z - s.z
                val dy = s.y - entity.y
                return dx * dx + dz * dz <= 2.5 * 2.5 && dy in -1.0..5.0
            }
    }

    /** Same, but always real size (egg sacs, beacon: a bigger box makes no sense there). */
    open class FixedTarget(override val entity: Entity, private val setting: () -> HitboxSetting) : dev.ice.render.HighlightTarget {
        override val color: Int get() = setting().color.current()
        override val scale: Double get() = 1.0
        override val style get() = setting().style
        override val thickness get() = setting().thickness
    }

    /**
     * Egg sac: the sac is the item on the head of an (invisible) armor stand, the stand's own box is at its feet.
     * The box goes around the head instead (small stands have it lower).
     */
    class HeadTarget(entity: ArmorStand, setting: () -> HitboxSetting) : FixedTarget(entity, setting) {
        override fun box(entityBox: net.minecraft.world.phys.AABB): net.minecraft.world.phys.AABB {
            val small = runCatching { (entity as ArmorStand).isSmall }.getOrDefault(false)
            val cx = (entityBox.minX + entityBox.maxX) / 2
            val cz = (entityBox.minZ + entityBox.maxZ) / 2
            val bottom = entityBox.minY + if (small) 0.6 else 1.35
            val half = if (small) 0.25 else 0.4
            return net.minecraft.world.phys.AABB(cx - half, bottom, cz - half, cx + half, bottom + half * 2, cz + half)
        }
    }

    /** Found targets; rescanned every 5 ticks, drawn every frame. */
    @Volatile
    var targets: List<dev.ice.render.HighlightTarget> = emptyList()
        private set

    /** Entities not to render at all (dead T5 Sven wolves + their nametags); read by MixinEntityRenderDispatcher. */
    @Volatile
    var hiddenEntities: Set<Int> = emptySet()
        private set

    /** "Howling Wolf 0/8M❤": a chief with no health left. */
    private val deadHealth = Regex("(?:^|\\s)0/[\\d.,]+[kKmMbB]?❤")

    /** A Packmaster Soul was seen in the last scan: scan every tick then (possession moves fast). */
    @Volatile
    private var t5Active = false

    @JvmStatic
    fun shouldHide(entity: Entity): Boolean = entity.id in hiddenEntities

    /** Block highlights (placed Voidgloom beacon): box + color. */
    @Volatile
    var blockBoxes: List<Pair<net.minecraft.world.phys.AABB, () -> HitboxSetting>> = emptyList()
        private set

    /** Placed beacon blocks found by the last block scan (kept between scans). */
    private var beaconBlocks: List<net.minecraft.world.phys.AABB> = emptyList()

    /** Fix Ghast Sounds works only on the Crimson Isle. */
    @Volatile
    private var onCrimsonIsle = false

    /** Позиции табличек слеер-боссов и мини-боссов рядом (любой слеер) — для глушения звуков гастов. */
    @Volatile
    private var slayerPositions: List<DoubleArray> = emptyList()

    /** Last time a slayer boss / miniboss / Inferno demon was within 20 blocks of you (fight is going on). */
    @Volatile
    private var lastSlayerNearby = 0L

    /** Inferno Demonlord's demons (SkyHanni MobFinder), named with circled letters on their nametags. */
    private val infernoDemons = listOf("ⓆⓊⒶⓏⒾⒾ", "ⓉⓎⓅⒽⓄⒺⓊⓈ", "Quazii", "Typhoeus")

    fun onWorldChange() {
        targets = emptyList()
        lastAttunement.clear()
        boundMob.clear()
        t5Active = false
        blockBoxes = emptyList()
        beaconBlocks = emptyList()
        hiddenEntities = emptySet()
        slayerPositions = emptyList()
        lastSlayerNearby = 0L
    }

    /** Entities near you, read once per scan and shared by the hitboxes and the sound mute. */
    private class Nearby(
        val stands: List<Pair<ArmorStand, String>>,
        val plainStands: List<ArmorStand>,
        val mobs: List<LivingEntity>,
    )

    private fun anySlayerEnabled() = slayers.let {
        it.revenant.enabled || it.tarantula.enabled || it.sven.enabled || it.voidgloom.enabled || it.inferno.enabled || it.vampire.enabled
    }

    fun onTick(ticks: Int) {
        // Every tick while attunement colors are on in the Crimson Isle (the color flips fast), else every 2nd
        // (also every tick during a T5 Sven fight with the T5 Solver on)
        if (ticks % 2 != 0 && !(slayers.attunement.enabled && onCrimsonIsle) && !(t5Active && slayers.t5Solver)) return
        onCrimsonIsle = SkyBlockData.currentIsland == "Crimson Isle"
        // Bosses and minibosses exist only during a slayer quest; ghast sounds only matter on the Crimson Isle.
        // Anywhere else (Garden, dungeons...) the entities aren't looked at at all
        val questActive = SkyBlockData.scoreboardLines.any { it.trim() == "Slayer Quest" }
        val hitboxes = anySlayerEnabled() && questActive
        val ghasts = config.muteGhastSounds && onCrimsonIsle
        if (!hitboxes && !ghasts) {
            if (targets.isNotEmpty() || blockBoxes.isNotEmpty() || hiddenEntities.isNotEmpty()) onWorldChange()
            return
        }
        val nearby = collectNearby() ?: return
        slayerPositions = if (ghasts) findSlayerMobs(nearby) else emptyList()
        if (hitboxes) {
            targets = scan(nearby, ticks)
        } else if (targets.isNotEmpty() || blockBoxes.isNotEmpty() || hiddenEntities.isNotEmpty()) {
            targets = emptyList()
            blockBoxes = emptyList()
                hiddenEntities = emptySet()
        }
    }

    /** One pass over the entities within [SCAN_RADIUS]. */
    private fun collectNearby(): Nearby? {
        val player = mc.player ?: return null
        val level = mc.level ?: return null
        val stands = ArrayList<Pair<ArmorStand, String>>()
        val plainStands = ArrayList<ArmorStand>()
        val mobs = ArrayList<LivingEntity>()
        val radiusSq = SCAN_RADIUS * SCAN_RADIUS
        for (entity in level.entitiesForRendering()) {
            val dx = entity.x - player.x
            val dy = entity.y - player.y
            val dz = entity.z - player.z
            if (dx * dx + dy * dy + dz * dz > radiusSq) continue
            when (entity) {
                is ArmorStand -> {
                    val name = if (entity.hasCustomName()) SkyBlockData.stripColor(entity.customName?.string.orEmpty()) else ""
                    if (name.isNotBlank()) stands += entity to name else plainStands += entity
                }
                is Player -> {}
                is LivingEntity -> if (entity.isAlive) mobs += entity
            }
        }
        return Nearby(stands, plainStands, mobs)
    }

    private fun findSlayerMobs(nearby: Nearby): List<DoubleArray> {
        val player = mc.player ?: return emptyList()
        val result = ArrayList<DoubleArray>()
        for ((entity, text) in nearby.stands) {
            if (entity.distanceTo(player) > 32f) continue
            val isSlayer = Slayer.entries.any { s -> s.bossNames.any { it in text } || s.miniBosses.any { it in text } } ||
                infernoDemons.any { it in text }
            if (isSlayer) {
                result += doubleArrayOf(entity.x, entity.y, entity.z)
                if (entity.distanceTo(player) <= 20f) lastSlayerNearby = System.currentTimeMillis()
            }
        }
        return result
    }

    private fun DoubleArray.distSq(x: Double, y: Double, z: Double): Double {
        val dx = this[0] - x
        val dy = this[1] - y
        val dz = this[2] - z
        return dx * dx + dy * dy + dz * dz
    }

    /**
     * Вызывается из MixinSoundEngine. Hypixel проигрывает звуки гастов при ударах по слеерам.
     * Глушим entity.ghast.* только во время боя со слеером (босс, мини-босс или демоны Demonlord'а были
     * в пределах 20 блоков за последние 5 с): звук в 10 блоках от слеера или от вас. Иначе не трогаем.
     */
    @JvmStatic
    fun shouldMuteSound(soundPath: String, x: Double, y: Double, z: Double): Boolean {
        if (!config.muteGhastSounds || !onCrimsonIsle || !soundPath.startsWith("entity.ghast.")) return false
        // Fight = a slayer mob was within 20 blocks during the last 5 seconds
        // (the nametag can disappear for a moment, e.g. while the Demonlord's demons are out)
        if (System.currentTimeMillis() - lastSlayerNearby > 5000) return false
        if (slayerPositions.any { it.distSq(x, y, z) <= 10.0 * 10.0 }) return true
        val player = mc.player ?: return false
        val dx = player.x - x
        val dy = player.y - y
        val dz = player.z - z
        return dx * dx + dy * dy + dz * dz <= 10.0 * 10.0
    }

    /** Sven Tier V: wolves that carry your "SLAYER BOSS" tag besides Packmaster Soul. */
    private val svenWolves = listOf("Explosive Wolf", "Ranger Wolf", "Howling Wolf", "Warrior Wolf")

    private val eggSacTimer = Regex("^\\d+s \\d+/\\d+$")

    /** [line] is one of the stacked nametag lines of [tag]: right above / below it (not just anywhere close). */
    private fun nametagLine(line: ArmorStand, tag: ArmorStand): Boolean {
        val dx = line.x - tag.x
        val dz = line.z - tag.z
        return dx * dx + dz * dz < 0.3 * 0.3 && Math.abs(line.y - tag.y) < 1.0
    }

    /**
     * The possessed Alpha Chief: one the boss rides / carries, else the chief the boss is inside of (within 2 blocks).
     * None while the boss is away from every chief (Dematerialization, Polterage at 33%: it attacks you itself).
     */
    private fun possessedChief(boss: LivingEntity, chiefs: List<Pair<LivingEntity, ArmorStand>>): Pair<LivingEntity, ArmorStand>? {
        chiefs.firstOrNull { (wolf, _) -> boss.vehicle === wolf || wolf.vehicle === boss || wolf.hasPassenger(boss) }?.let { return it }
        val nearest = chiefs.minByOrNull { (wolf, _) -> wolf.distanceToSqr(boss) } ?: return null
        return nearest.takeIf { it.first.distanceToSqr(boss) <= 2.0 * 2.0 }
    }

    private fun scan(nearby: Nearby, ticks: Int): List<dev.ice.render.HighlightTarget> {
        val player = mc.player ?: return emptyList()
        val level = mc.level ?: return emptyList()
        val myName = player.name.string
        val stands = nearby.stands
        val plainStands = nearby.plainStands
        val mobs = nearby.mobs

        val result = LinkedHashMap<Int, dev.ice.render.HighlightTarget>()
        val hidden = HashSet<Int>()
        val boxes = ArrayList<Pair<net.minecraft.world.phys.AABB, () -> HitboxSetting>>()
        val ownBosses = ArrayList<Pair<Slayer, LivingEntity>>()
        // T5 Solver: your T5 wolves and Packmaster Soul, matched after the loop
        val t5Wolves = ArrayList<Pair<LivingEntity, ArmorStand>>()
        val deadWolves = HashSet<Int>()
        var packmaster: Pair<LivingEntity, ArmorStand>? = null

        // Own boss: "<you>'s SLAYER BOSS" nametag; the slayer type from the boss name next to it
        for ((stand, text) in stands) {
            val owner = ownerPatterns.firstNotNullOfOrNull { it.find(text)?.groupValues?.get(1) } ?: continue
            if (!owner.equals(myName, ignoreCase = true)) continue
            // The mob's own name line sits right next to its owner line: take the closest name stand first
            // (T5 wolves stand next to the boss, so "any name within 3 blocks" could pick the wrong one)
            val nearbyNames = stands.asSequence()
                .filter { (other, _) -> other !== stand && other.distanceTo(stand) < 3.0 }
                .sortedBy { (other, _) -> other.distanceTo(stand) }
                .map { it.second }
                .toList()
            val ownName = nearbyNames.firstOrNull { n ->
                svenWolves.any { it in n } || n.contains(" Wolf") || Slayer.entries.any { s -> s.bossNames.any { it in n } }
            } ?: continue
            // Tarantula: a small spider sits on the boss until its last phase; the boss is the biggest mob there
            val tarantula = ownName.contains("Tarantula") || ownName.contains("Brood")
            val mob = (if (tarantula) largestMobUnder(stand, mobs) else mobUnder(stand, mobs)) ?: continue

            // Sven T5 wolves (each has its own SLAYER BOSS tag)
            if (Slayer.SVEN.bossNames.none { it in ownName }) {
                val wolf = svenWolves.firstOrNull { it in ownName }
                val otherWolf = wolf == null && ownName.contains(" Wolf")
                if (wolf != null || otherWolf) {
                    ownBosses += Slayer.SVEN to mob
                    // Only the T5 Solver highlights / hides wolves
                    if (slayers.sven.enabled && slayers.t5Solver) {
                        t5Wolves += mob to stand
                        // A killed chief ("Howling Wolf 0/8M❤") is never the one to hit any more
                        if (mob.isDeadOrDying || deadHealth.containsMatchIn(ownName)) deadWolves += mob.id
                    }
                    continue
                }
            }

            val slayer = Slayer.entries.firstOrNull { s -> s.bossNames.any { it in ownName } } ?: continue
            ownBosses += slayer to mob
            if (slayer == Slayer.SVEN && "Packmaster Soul" in ownName) packmaster = mob to stand
            val settings = slayer.settings()
            if (!settings.enabled) continue
            when {
                // Demonlord: color of the dagger attunement to hit it with (nothing drawn until it is known)
                slayer == Slayer.INFERNO && slayers.attunement.enabled -> {
                    val color = attunementColor(mob, stands)
                    if (color != null) result[mob.id] = Target(mob, stand, { slayers.attunement }, color)
                }
                settings.ownBoss.enabled -> result[mob.id] = Target(mob, stand, { slayer.settings().ownBoss })
            }
        }

        // T5 Solver (The Alpha Council): Packmaster Soul possesses one of the 4 Alpha Chiefs and stays inside it;
        // killing the possessed one leaves the boss vulnerable. Only that chief is highlighted, in the boss's color.
        val soul = packmaster
        t5Active = soul != null
        if (slayers.t5Solver && slayers.sven.enabled && soul != null) {
            val alive = t5Wolves.filter { it.first.id !in deadWolves }
            val possessed = if (alive.isEmpty()) null else possessedChief(soul.first, alive)
            possessed?.let { (wolf, stand) -> result[wolf.id] = Target(wolf, stand, { slayers.sven.ownBoss }) }
            // Hide wrong wolves: every chief but the possessed one (all of them while none is possessed) isn't rendered
            if (slayers.hideWrongWolves) {
                // The boss's own nametag lines (name / HP / owner) are never hidden, even when it stands by a chief
                val bossStand = soul.second
                val bossLines = stands.filter { (other, _) -> nametagLine(other, bossStand) }.mapTo(HashSet()) { it.first.id }
                bossLines += bossStand.id
                for ((wolf, stand) in t5Wolves) {
                    if (wolf === possessed?.first || wolf === soul.first) continue
                    hidden += wolf.id
                    if (stand.id !in bossLines) hidden += stand.id
                    stands.filter { (other, _) -> other.id !in bossLines && nametagLine(other, stand) }.forEach { hidden += it.first.id }
                }
            }
        }
        // Boss without a nametag (invisible while Dematerializing): your chiefs are still there, none is the one
        if (slayers.t5Solver && slayers.sven.enabled && soul == null && t5Wolves.isNotEmpty()) {
            t5Active = true
            if (slayers.hideWrongWolves) {
                for ((wolf, stand) in t5Wolves) {
                    hidden += wolf.id
                    hidden += stand.id
                    stands.filter { (other, _) -> nametagLine(other, stand) }.forEach { hidden += it.first.id }
                }
            }
        }

        // Minibosses
        for ((stand, text) in stands) {
            val slayer = Slayer.entries.firstOrNull { s -> s.miniBosses.any { it in text } } ?: continue
            val settings = slayer.settings()
            if (!settings.enabled || !settings.minibosses.enabled) continue
            val mob = mobUnder(stand, mobs) ?: continue
            result.putIfAbsent(mob.id, Target(mob, stand, { slayer.settings().minibosses }))
        }

        // Inferno Demonlord demons: Quazii (wither skeleton) and Typhoeus (piglin), each with its own setting
        if (slayers.inferno.enabled) {
            for ((stand, text) in stands) {
                val setting: () -> HitboxSetting = when {
                    "ⓆⓊⒶⓏⒾⒾ" in text || "Quazii" in text -> { -> slayers.quazii }
                    "ⓉⓎⓅⒽⓄⒺⓊⓈ" in text || "Typhoeus" in text -> { -> slayers.typhoeus }
                    else -> continue
                }
                val attunement = slayers.attunement.enabled
                if (!attunement && !setting().enabled) continue
                val mob = mobUnder(stand, mobs) ?: continue
                if (attunement) {
                    val color = attunementColor(mob, stands) ?: continue
                    result.putIfAbsent(mob.id, Target(mob, stand, { slayers.attunement }, color))
                } else {
                    result.putIfAbsent(mob.id, Target(mob, stand, setting))
                }
            }
        }

        // Tarantula egg sacs (SkyHanni SpiderEggSacHighlighter): "SHOOT ME!" + timer "5s 1/3" + the head stands
        if (slayers.tarantula.enabled && slayers.eggSacs.enabled) {
            val shootMe = stands.filter { it.second.equals("SHOOT ME!", ignoreCase = true) }.map { it.first }
            for ((timer, text) in stands) {
                if (!eggSacTimer.matches(text)) continue
                if (shootMe.none { it.distanceTo(timer) < 2.5f }) continue
                val parts = plainStands.filter { it.distanceTo(timer) < 1.2f }
                // The sac's head stand (nearest stand without a name), boxed around its head
                val head = parts.minByOrNull { it.distanceTo(timer) }
                if (head != null) result.putIfAbsent(head.id, HeadTarget(head) { slayers.eggSacs })
                else result.putIfAbsent(timer.id, FixedTarget(timer) { slayers.eggSacs })
            }
        }

        // Voidgloom beacon (SkyHanni EndermanSlayerFeatures): thrown = armor stand wearing a Beacon,
        // placed = beacon block near your boss
        if (slayers.voidgloom.enabled && slayers.beacon.enabled) {
            for (stand in plainStands + stands.map { it.first }) {
                val helmet = runCatching { stand.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD) }.getOrNull() ?: continue
                if (helmet.isEmpty || SkyBlockData.stripColor(helmet.hoverName.string) != "Beacon") continue
                result.putIfAbsent(stand.id, FixedTarget(stand) { slayers.beacon })
            }
            // Placed beacon: 6,875 blocks around the boss, so only every 10 ticks (found blocks kept in between)
            val hasBoss = ownBosses.any { it.first == Slayer.VOIDGLOOM }
            if (!hasBoss) {
                beaconBlocks = emptyList()
            } else if (ticks % 10 == 0) {
                val found = ArrayList<net.minecraft.world.phys.AABB>()
                for ((slayer, boss) in ownBosses) {
                    if (slayer != Slayer.VOIDGLOOM) continue
                    val bx = Math.floor(boss.x).toInt()
                    val by = Math.floor(boss.y).toInt()
                    val bz = Math.floor(boss.z).toInt()
                    for (dx in -12..12) for (dy in -4..6) for (dz in -12..12) {
                        val pos = net.minecraft.core.BlockPos(bx + dx, by + dy, bz + dz)
                        val id = runCatching { level.getBlockState(pos).block.descriptionId }.getOrNull() ?: continue
                        if (id != "block.minecraft.beacon") continue
                        val x = (bx + dx).toDouble()
                        val y = (by + dy).toDouble()
                        val z = (bz + dz).toDouble()
                        found += net.minecraft.world.phys.AABB(x, y, z, x + 1, y + 1, z + 1)
                    }
                }
                beaconBlocks = found
            }
            for (box in beaconBlocks) boxes += box to { slayers.beacon }
        } else {
            beaconBlocks = emptyList()
        }

        blockBoxes = boxes
        hiddenEntities = hidden
        return result.values.toList()
    }

    /** Ближайший моб под табличкой (табличка висит над головой моба). */
    /** The biggest mob under a nametag (Tarantula Broodfather with a small spider on it). */
    /**
     * Nametag -> mob it belongs to. Hypixel spawns a mob and then its nametag stands, so the stand's entity id is
     * just above the mob's: a mob with an id 1-6 below the stand wins over a merely closer one. The pairing is kept
     * (sticky) while that mob stays near, so the hitbox doesn't jump to another mob walking by.
     */
    private val boundMob = HashMap<Int, Int>()

    private fun pick(stand: ArmorStand, candidates: List<LivingEntity>, fallback: (List<LivingEntity>) -> LivingEntity?): LivingEntity? {
        if (candidates.isEmpty()) return null
        boundMob[stand.id]?.let { id -> candidates.firstOrNull { it.id == id }?.let { return it } }
        val byId = candidates.filter { stand.id - it.id in 1..6 }.maxByOrNull { it.id }
        val mob = byId ?: fallback(candidates) ?: return null
        if (boundMob.size > 256) boundMob.clear()
        boundMob[stand.id] = mob.id
        return mob
    }

    private fun near(stand: ArmorStand, mob: LivingEntity, xz: Double): Boolean {
        val dx = mob.x - stand.x
        val dz = mob.z - stand.z
        val dy = stand.y - mob.y
        return dx * dx + dz * dz <= xz * xz && dy in -0.5..NAMETAG_SEARCH_BELOW
    }

    private fun largestMobUnder(stand: ArmorStand, mobs: List<LivingEntity>): LivingEntity? =
        pick(stand, mobs.filter { near(stand, it, 2.5) }) { c ->
            c.maxByOrNull { mob -> mob.boundingBox.let { (it.maxX - it.minX) * (it.maxY - it.minY) * (it.maxZ - it.minZ) } }
        }

    private fun mobUnder(stand: ArmorStand, mobs: List<LivingEntity>): LivingEntity? =
        pick(stand, mobs.filter { near(stand, it, NAMETAG_SEARCH_XZ) }) { c ->
            c.minByOrNull { mob ->
                val dx = mob.x - stand.x
                val dz = mob.z - stand.z
                dx * dx + dz * dz + (stand.y - mob.y).let { it * it } * 0.1
            }
        }

    /**
     * Inferno Demonlord attunement (SkyHanni HellionShield): the nametag next to the boss / demon shows
     * ASHEN, SPIRIT, CRYSTAL or AURIC - the dagger attunement it has to be hit with.
     */
    private enum class Attunement(val color: Int) {
        ASHEN(0xCC000000.toInt()),
        SPIRIT(0xCCFFFFFF.toInt()),
        CRYSTAL(0xCC55FFFF.toInt()),
        AURIC(0xCCFFFF55.toInt()),
    }

    private fun attunementOf(text: String): Attunement? {
        val upper = text.uppercase()
        return Attunement.entries.firstOrNull { it.name in upper }
    }

    /** Last attunement color per mob: kept for a moment when its nametag is replaced (no blinking). */
    private class Remembered(val color: Int, val at: Long)

    private val lastAttunement = HashMap<Int, Remembered>()
    private const val ATTUNEMENT_KEEP_MS = 1_500L

    /** The attunement color of [mob] from the nametag next to it, or the last one seen in the last 1.5 s. */
    private fun attunementColor(mob: LivingEntity, stands: List<Pair<ArmorStand, String>>): (() -> Int)? {
        val now = System.currentTimeMillis()
        for ((stand, text) in stands) {
            val dx = stand.x - mob.x
            val dz = stand.z - mob.z
            if (dx * dx + dz * dz > 3.0 * 3.0 || Math.abs(stand.y - mob.y) > 4.0) continue
            val found = attunementOf(text) ?: continue
            lastAttunement[mob.id] = Remembered(found.color, now)
            if (lastAttunement.size > 64) lastAttunement.entries.removeIf { now - it.value.at > ATTUNEMENT_KEEP_MS }
            val color = found.color
            return { color }
        }
        val kept = lastAttunement[mob.id]?.takeIf { now - it.at <= ATTUNEMENT_KEEP_MS } ?: return null
        val color = kept.color
        return { color }
    }
}
