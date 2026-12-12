package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.render.HighlightTarget
import dev.ice.render.TitleOverlay
import dev.ice.utils.Sounds
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.decoration.ArmorStand

/**
 * Misc -> Trapper Solver (SkyHanni TrevorSolver / TrevorFeatures):
 *  - after "[NPC] Trevor: You can find your <RARITY> animal near the <area>." the animal is looked for on
 *    The Farming Islands: a cow / horse / sheep / pig / rabbit / chicken with a Trevor health (100 ... 30,000,
 *    doubled with Derpy) or under a "<Rarity> <Animal>" nametag;
 *  - found: a box around it (depth tested: only while you can see it);
 *  - Mob Dead Warning: "Return to the Trapper soon to get a new animal to hunt!" -> title + sound.
 * Visual only.
 */
object TrapperSolver : Listener {
    private val config get() = Config.misc.trapper

    private val trapperPattern = Regex("^\\[NPC] Trevor: You can find your (\\w+) animal near the (.+)\\.$")
    private const val MOB_DIED = "Return to the Trapper soon to get a new animal to hunt!"
    private const val OUT_OF_TIME = "You ran out of time and the animal disappeared!"
    private val killedPattern = Regex("^Killing the animal rewarded you .*$")
    private val diedRandomlyPattern = Regex("^Your mob died randomly, you are rewarded .*$")
    private var lastDeadWarning = 0L
    /** You killed it yourself: a following "Return to the Trapper soon..." isn't a death. */
    private var lastKill = 0L

    /** SkyHanni TrevorSolver.animalHealths (x2 with Derpy). */
    private val healths = setOf(100, 200, 500, 1000, 2000, 5000, 10000, 30000).flatMap { listOf(it, it * 2) }.toSet()
    private val animals = setOf("cow", "horse", "sheep", "pig", "rabbit", "chicken")
    private val rarityName = Regex("(?:^|\\s)(Trackable|Untrackable|Undetected|Endangered|Elusive) (Cow|Horse|Sheep|Pig|Rabbit|Chicken)\\b", RegexOption.IGNORE_CASE)

    private var questActive = false
    private var mob: LivingEntity? = null

    /** The animal for HitboxRenderer (depth tested). */
    @Volatile
    var targets: List<HighlightTarget> = emptyList()
        private set

    private class Target(override val entity: LivingEntity) : HighlightTarget {
        private val setting get() = Config.misc.trapper.highlight
        override val color: Int get() = setting.color.current()
        override val scale = 1.0
        override val style get() = setting.style
        override val thickness: Double get() = setting.thickness * 1.5
        override val valid: Boolean get() = !entity.isRemoved && entity.isAlive
    }

    private fun onFarmingIslands() = SkyBlockData.currentIsland == "The Farming Islands"

    private fun reset() {
        questActive = false
        mob = null
        targets = emptyList()
    }

    override fun onChat(message: String) {
        val text = message.trim()
        trapperPattern.matchEntire(text)?.let {
            questActive = true
            mob = null
            update()
            return
        }
        if (text == MOB_DIED || diedRandomlyPattern.matches(text)) {
            // Both messages come for one death: one warning
            val now = System.currentTimeMillis()
            if (config.mobDeadWarning && now - lastDeadWarning > 3_000 && now - lastKill > 3_000) {
                lastDeadWarning = System.currentTimeMillis()
                TitleOverlay.show("§2Mob Died", 1_500)
                Sounds.playWarning(dev.ice.utils.Sounds.Alert.TRAPPER)
            }
            reset()
            return
        }
        if (killedPattern.matches(text)) lastKill = System.currentTimeMillis()
        if (text == OUT_OF_TIME || killedPattern.matches(text)) reset()
    }

    override fun onTick(ticks: Int) {
        if (!questActive) return
        // Looking for the mob: every tick (it shows up the moment it loads); following it: 2x a second
        val tracking = mob?.let { !it.isRemoved && it.isAlive } == true
        if (tracking && ticks % 10 != 0) return
        if (!config.highlight.enabled || !onFarmingIslands()) {
            if (targets.isNotEmpty()) targets = emptyList()
            return
        }
        val current = mob
        if (current == null || current.isRemoved || !current.isAlive) {
            val found = findMob()
            val changed = found !== mob
            mob = found
            if (changed) update()
        }
        // Refreshed 2x a second (settings changed, back on the island...)
        if (ticks % 10 == 0) update()
    }

    private fun isAnimal(entity: LivingEntity): Boolean =
        runCatching { BuiltInRegistries.ENTITY_TYPE.getKey(entity.type).path }.getOrNull() in animals

    private fun findMob(): LivingEntity? {
        val level = mc.level ?: return null
        val living = ArrayList<LivingEntity>()
        val tags = ArrayList<ArmorStand>()
        for (entity in level.entitiesForRendering()) {
            when {
                entity is ArmorStand -> if (entity.hasCustomName() && rarityName.containsMatchIn(SkyBlockData.stripColor(entity.customName?.string.orEmpty()))) tags += entity
                entity is LivingEntity && entity.isAlive && isAnimal(entity) -> living += entity
            }
        }
        // Under a "<Rarity> <Animal>" nametag (the closest animal below it)
        for (tag in tags) {
            living.filter { it.distanceToSqr(tag) < 4.0 * 4.0 && it.y <= tag.y }.minByOrNull { it.distanceToSqr(tag) }?.let { return it }
        }
        // Trevor health, only in the Mushroom Desert (the animals of The Barn have other health anyway)
        return living.firstOrNull { it.maxHealth.toInt() in healths && it.x in 90.0..340.0 && it.z in -580.0..-340.0 }
    }

    private fun update() {
        val target = mob?.takeIf { !it.isRemoved && it.isAlive }
        targets = if (target != null && config.highlight.enabled) listOf(Target(target)) else emptyList()
    }

    override fun onWorldChange() {
        // The quest goes on after a server change; the mob has to be found again
        mob = null
        targets = emptyList()
    }
}

/**
 * Trapper Solver -> Better quest accept (SkyHanni TrevorFeatures "accept with a key", done with a click):
 * Trevor's "Click an option: [YES] - [NO]" prompt is remembered (the command of [YES]); with the chat open,
 * a click anywhere accepts it - the same command clicking [YES] sends. Only for Trevor, for 30 s.
 */
object TrapperQuestAccept {
    private val config get() = Config.misc.trapper

    private val trevorLine = Regex("^\\[NPC] Trevor: .*$")
    private val promptLine = Regex("Click an option: \\[YES] - \\[NO]")

    private var lastTrevor = 0L
    private var command: String? = null
    private var commandTime = 0L

    private val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<net.minecraft.client.gui.screens.Screen, Boolean>())

    fun register() {
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is net.minecraft.client.gui.screens.ChatScreen || !hooked.add(screen)) return@register
            net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register { _, _ -> !accept() }
        }
    }

    /** Raw chat component: Trevor's lines and the [YES] - [NO] prompt. */
    fun onChatComponent(message: net.minecraft.network.chat.Component) {
        val clean = SkyBlockData.stripColor(message.string).trim()
        // Trevor's line can come alone or in the same message as the prompt
        if (clean.lines().any { trevorLine.matches(it.trim()) }) lastTrevor = System.currentTimeMillis()
        if (!promptLine.containsMatchIn(clean)) return
        // Only Trevor's prompt (his line came just before), only on The Farming Islands
        if (System.currentTimeMillis() - lastTrevor > 10_000 || SkyBlockData.currentIsland != "The Farming Islands") return
        val parts = runCatching { message.toFlatList() }.getOrNull().orEmpty() + message
        val yes = parts.firstNotNullOfOrNull { part ->
            (part.style.clickEvent as? net.minecraft.network.chat.ClickEvent.RunCommand)?.command()?.takeIf { it.contains("YES", ignoreCase = true) }
        } ?: return
        command = yes
        commandTime = System.currentTimeMillis()
    }

    /** A click with the chat open: true = the quest was accepted (the click is used up). */
    private fun accept(): Boolean {
        if (!config.betterAccept) return false
        val cmd = command ?: return false
        if (System.currentTimeMillis() - commandTime > 30_000) {
            command = null
            return false
        }
        command = null
        mc.player?.connection?.sendCommand(cmd.removePrefix("/"))
        return true
    }
}
