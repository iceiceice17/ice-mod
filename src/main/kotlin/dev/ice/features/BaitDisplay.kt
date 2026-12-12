package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.BaitConfig
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import dev.ice.utils.now
import net.minecraft.core.component.DataComponents
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.projectile.FishingHook
import net.minecraft.world.item.ItemStack

/**
 * Fishing -> Bait (like Wallahi's Bait overlay / bait alert): the bait in use and how many are left (its "Bait
 * Remaining:" line), shown while fishing (a bobber out in the last 5 minutes). Alert (title, chat, sound) when it
 * drops to the set amount or less - once per bait, again only after it was above it.
 * Fishing QoL -> Hide other players' bobbers is here too.
 */
object BaitDisplay : HudFeature {
    private val config: BaitConfig get() = Config.data.fishing.bait

    override val label = "Bait"
    override val position get() = config.position
    override val defaultPosition get() = BaitConfig.DEFAULT_POSITION

    private class Bait(val name: String, val color: String, val remaining: Int, val icon: ItemStack)

    private var bait: Bait? = null
    private var lastFishing = 0L
    /** Baits already alerted (by name) until they are above the threshold again. */
    private val alerted = HashSet<String>()

    override fun isEnabled() = config.hud

    override fun shownInEditor() = config.hud

    override fun onWorldChange() {
        bait = null
    }

    private fun fishing() = lastFishing > 0 && now() - lastFishing < 5 * 60_000

    private fun lore(stack: ItemStack): List<String> =
        stack.get(DataComponents.LORE)?.lines()?.map { SkyBlockData.stripColor(it.string) }.orEmpty()

    /** The bait item: the last hotbar slot (where Hypixel shows it) or any item with "Bait Remaining:". */
    private fun readBait(): Bait? {
        val inventory = mc.player?.inventory ?: return null
        val slots = listOf(8) + (0 until 36).filter { it != 8 }
        for (i in slots) {
            val stack = inventory.getItem(i)
            if (stack.isEmpty) continue
            val line = lore(stack).firstOrNull { it.contains("Bait Remaining:") } ?: continue
            val remaining = line.substringAfter(':').trim().replace(",", "").toIntOrNull() ?: continue
            val raw = stack.hoverName.string
            val color = Regex("§.").find(raw)?.value ?: "§b"
            return Bait(SkyBlockData.stripColor(raw).trim(), color, remaining, stack.copyWithCount(1))
        }
        return null
    }

    override fun onTick(ticks: Int) {
        if (!config.hud && !config.alert) return
        if (mc.player?.fishing != null) lastFishing = now()
        if (ticks % 20 != 0) return
        if (SkyBlockData.currentIsland == null || !fishing()) {
            bait = null
            return
        }
        val current = readBait()
        bait = current
        current ?: return
        if (current.remaining > config.threshold) {
            alerted.remove(current.name)
            return
        }
        if (config.alert && alerted.add(current.name)) {
            val text = config.text.replace('&', '§')
            TitleOverlay.show(text, 1800L)
            Chat.send("$text §7(${current.color}${current.name}§7: §c${current.remaining}§7)")
            Sounds.playWarning(Sounds.Alert.BAIT)
        }
    }

    override fun lines(): List<HudLine> {
        if (!config.hud || !fishing()) return emptyList()
        val b = bait ?: return listOf(HudLine("§fBait§7: §cN/A"))
        val color = if (b.remaining <= config.threshold) "§c" else "§f"
        return listOf(HudLine("${b.color}${b.name}§7: $color${"%,d".format(java.util.Locale.ROOT, b.remaining)}", icon = b.icon))
    }

    override fun previewLines() = listOf(HudLine("§bWhale Bait§7: §f1,234", icon = dev.ice.utils.ItemIcons.forItem("Whale Bait")))

    /** Fishing QoL -> Hide other players' bobbers: a bobber that isn't yours isn't drawn (nor its line). */
    @JvmStatic
    fun shouldHideBobber(entity: Entity): Boolean {
        if (!Config.data.fishing.hideOtherBobbers || entity !is FishingHook) return false
        val owner = entity.playerOwner ?: return false
        return owner !== mc.player
    }
}
