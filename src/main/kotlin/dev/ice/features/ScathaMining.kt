package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.ScathaConfig
import dev.ice.config.ScathaStats
import dev.ice.data.PestTracker
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import dev.ice.utils.addSeparators
import dev.ice.utils.formatDuration
import dev.ice.utils.now
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.phys.AABB

/**
 * Mining -> Scatha Mining (like Scatha-Pro, Crystal Hollows only):
 *  - worms / Scathas by their name tag ("[Lv5] Stoneworm 5,000/5,000❤", "... Scatha ...❤"), found within 60x10x60;
 *    a name tag that disappears within ~27 blocks before its 30 s lifetime ran out counts as a kill
 *    (Scatha-Pro DISAPPEAR_CLOSE), one that disappears at the end of its lifetime is a despawn;
 *  - Scatha pets from "PET DROP! Scatha" (rarity from the name color), with the Scatha kills it took;
 *  - Tunnel Vision (pickaxe ability): "You used your Tunnel Vision Pickaxe Ability!" -> 30 s effect, cooldown from
 *    the held pickaxe's lore; "Tunnel Vision is now available!" / "Your pickaxe ability is on cooldown for Ns." sync it.
 * HUD: pets, Scatha / worm kills, Scathas since the last pet, Tunnel Vision effect / cooldown.
 * Alerts: Scatha spawn, Tunnel Vision ready.
 */
object ScathaMining : HudFeature {
    private val config: ScathaConfig get() = Config.mining.scatha

    override val label = "Scatha Mining"
    override val position get() = config.position
    override val defaultPosition get() = ScathaConfig.DEFAULT_POSITION

    private const val WORM_LIFETIME = 30_000L
    private const val TUNNEL_VISION_EFFECT = 30_000L
    private const val HEART = '❤'

    private fun inHollows() = SkyBlockData.currentIsland.equals("Crystal Hollows", ignoreCase = true)

    private val anyEnabled get() = config.hud || config.scathaSpawnAlert || config.abilityReadyAlert || config.petDropMessage

    // ---------------- Data ----------------

    @Suppress("SENSELESS_COMPARISON")
    private fun stats(): ScathaStats = Config.data.scathaStats.getOrPut(PestTracker.profileId) { ScathaStats() }

    // ---------------- Worms ----------------

    private class Worm(val entity: ArmorStand, val scatha: Boolean, val firstSeen: Long)

    /** Name tags being watched (entity id -> worm). */
    private val worms = HashMap<Int, Worm>()
    /** Worms already seen (entity id -> first seen): one that leaves the tag distance and comes back isn't new. */
    private val known = HashMap<Int, Long>()
    private var lastScathaKill = 0L
    /** A pet drop waiting for its Scatha kill to be counted (rarity, time). */
    private var pendingPet: Pair<String, Long>? = null

    private fun scanWorms() {
        val player = mc.player ?: return
        val level = mc.level ?: return
        val time = now()
        // Gone name tags: kill near the player, despawn at the end of the lifetime
        val iterator = worms.values.iterator()
        while (iterator.hasNext()) {
            val worm = iterator.next()
            if (!worm.entity.isRemoved) continue
            iterator.remove()
            val age = time - worm.firstSeen
            if (age >= WORM_LIFETIME - 2_000) continue
            val dx = Math.abs(worm.entity.x - player.x)
            val dz = Math.abs(worm.entity.z - player.z)
            if (dx <= 27.5 && dz <= 27.5) onKill(worm.scatha) else known[worm.entity.id] = worm.firstSeen
        }
        known.entries.removeIf { time - it.value > WORM_LIFETIME }

        val area = AABB.ofSize(player.position(), 60.0, 10.0, 60.0)
        for (stand in level.getEntitiesOfClass(ArmorStand::class.java, area) { it.id !in worms }) {
            val name = stand.customName?.string ?: continue
            if (name.indexOf(HEART) < 0) continue
            val scatha = when {
                name.contains(" Scatha ") -> true
                name.contains(" Stoneworm ") || name.contains(" Worm ") -> false
                else -> continue
            }
            val firstSeen = known.remove(stand.id)
            worms[stand.id] = Worm(stand, scatha, firstSeen ?: time)
            if (firstSeen == null && scatha && config.scathaSpawnAlert) alert(config.scathaAlertText)
        }
    }

    private fun onKill(scatha: Boolean) {
        val stats = stats()
        if (scatha) {
            stats.scathaKills++
            lastScathaKill = now()
        } else {
            stats.wormKills++
        }
        Config.save()
        pendingPet?.let { (rarity, time) -> if (scatha && now() - time < 3_000) petDropped(rarity) }
    }

    // ---------------- Pet drops ----------------

    private val rarityColors = mapOf(0x5555FF to "Rare", 0xAA00AA to "Epic", 0xFFAA00 to "Legendary")
    private val legacyRarity = mapOf('9' to "Rare", '5' to "Epic", '6' to "Legendary")

    /** Raw chat component (for the pet's name color). */
    fun onChatComponent(message: Component) {
        if (!anyEnabled) return
        val plain = SkyBlockData.stripColor(message.string).trim()
        if (!plain.startsWith("PET DROP! Scatha")) return
        val rarity = rarityOf(message) ?: "Unknown"
        // The kill of the Scatha that dropped it may be counted a moment later
        if (now() - lastScathaKill < 3_000) petDropped(rarity) else pendingPet = rarity to now()
    }

    private val legacyScatha = Regex("§([965])Scatha")

    private fun rarityOf(message: Component): String? {
        legacyScatha.find(message.string)?.let { return legacyRarity[it.groupValues[1][0]] }
        return runCatching {
            message.toFlatList().firstNotNullOfOrNull { part ->
                if (!part.string.contains("Scatha")) null else part.style.color?.value?.let { rarityColors[it and 0xFFFFFF] }
            }
        }.getOrNull()
    }

    private fun petDropped(rarity: String) {
        pendingPet = null
        val stats = stats()
        when (rarity) {
            "Rare" -> stats.rarePets++
            "Epic" -> stats.epicPets++
            "Legendary" -> stats.legendaryPets++
        }
        val took = stats.scathaKills - stats.scathaKillsAtLastDrop
        stats.scathaKillsAtLastDrop = stats.scathaKills
        Config.save()
        if (config.petDropMessage) {
            val color = when (rarity) { "Rare" -> "§9"; "Epic" -> "§5"; "Legendary" -> "§6"; else -> "§f" }
            mc.execute { Chat.send("§eScatha pet ($color$rarity§e) dropped after §c${took.addSeparators()} §eScatha ${if (took == 1L) "kill" else "kills"}!") }
        }
    }

    // ---------------- Tunnel Vision ----------------

    private var tunnelVisionStart = 0L
    private var cooldownEnd = 0L
    private var readyAlerted = true

    /** Cooldown (s) of Tunnel Vision from the held pickaxe's lore ("Cooldown: 120s" after "Ability: Tunnel Vision"). */
    private fun heldCooldown(): Int? {
        val stack = mc.player?.mainHandItem ?: return null
        val lines = stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string).trim() } ?: return null
        val start = lines.indexOfFirst { it.startsWith("Ability: Tunnel Vision") }.takeIf { it >= 0 } ?: return null
        return lines.drop(start + 1).firstOrNull { it.startsWith("Cooldown:") }
            ?.removePrefix("Cooldown:")?.trim()?.removeSuffix("s")?.trim()?.toIntOrNull()
    }

    private val cooldownMessage = Regex("^Your pickaxe ability is on cooldown for (\\d+)s\\.?$", RegexOption.IGNORE_CASE)

    override fun onChat(message: String) {
        if (!anyEnabled) return
        val text = message.trim()
        when {
            text.equals("You used your Tunnel Vision Pickaxe Ability!", ignoreCase = true) -> {
                tunnelVisionStart = now()
                cooldownEnd = heldCooldown()?.let { now() + it * 1000L } ?: 0L
                readyAlerted = false
            }
            text.equals("Tunnel Vision is now available!", ignoreCase = true) -> {
                cooldownEnd = 0L
                abilityReady()
            }
            else -> cooldownMessage.matchEntire(text)?.let { m ->
                val seconds = m.groupValues[1].toLongOrNull() ?: return
                cooldownEnd = now() + seconds * 1000L
                readyAlerted = false
            }
        }
    }

    private fun abilityReady() {
        if (readyAlerted) return
        readyAlerted = true
        if (config.abilityReadyAlert && inHollows()) alert(config.abilityAlertText)
    }

    private val colorCodes = Regex("&([0-9a-fk-or])")

    /** [text] with & color codes. */
    private fun alert(text: String) {
        TitleOverlay.show(text.replace(colorCodes, "§$1"), 1_500)
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.SCATHA)
    }

    // ---------------- Events ----------------

    override fun onTick(ticks: Int) {
        if (!anyEnabled || !inHollows()) {
            if (worms.isNotEmpty()) worms.clear()
            return
        }
        if (ticks % 2 == 0) scanWorms()
        pendingPet?.let { (rarity, time) -> if (now() - time > 3_000) petDropped(rarity) }
        // Our own timer ran out before Hypixel's message
        if (cooldownEnd > 0 && now() >= cooldownEnd) {
            cooldownEnd = 0L
            abilityReady()
        }
    }

    override fun onWorldChange() {
        worms.clear()
        known.clear()
    }

    // ---------------- HUD ----------------

    override fun isEnabled() = config.hud

    override fun shownInEditor() = isEnabled() && inHollows()

    override fun lines(): List<HudLine> {
        if (!isEnabled() || !inHollows()) return emptyList()
        return draw(stats())
    }

    override fun previewLines() = draw(ScathaStats().apply {
        rarePets = 3; epicPets = 2; legendaryPets = 1; scathaKills = 412; wormKills = 1650; scathaKillsAtLastDrop = 380
    }, preview = true)

    private fun draw(stats: ScathaStats, preview: Boolean = false): List<HudLine> = buildList {
        add(HudLine("§b§lScatha Mining"))
        if (config.showPets) add(HudLine("§7Pets: §9${stats.rarePets} §7/ §5${stats.epicPets} §7/ §6${stats.legendaryPets}"))
        if (config.showScathas) add(HudLine("§7Scathas: §c${stats.scathaKills.addSeparators()}"))
        if (config.showWorms) add(HudLine("§7Worms: §e${stats.wormKills.addSeparators()}"))
        if (config.showSinceLastPet) add(HudLine("§7Since last pet: §c${(stats.scathaKills - stats.scathaKillsAtLastDrop).coerceAtLeast(0).addSeparators()}"))
        if (!config.showTunnelVision) return@buildList
        val time = now()
        val ability = when {
            preview -> "§aActive §f18s"
            tunnelVisionStart > 0 && time - tunnelVisionStart < TUNNEL_VISION_EFFECT ->
                "§aActive §f${formatDuration(TUNNEL_VISION_EFFECT - (time - tunnelVisionStart) + 999)}"
            cooldownEnd > time -> "§cCooldown §f${formatDuration(cooldownEnd - time + 999)}"
            else -> "§aReady"
        }
        add(HudLine("§7Tunnel Vision: $ability"))
    }
}
