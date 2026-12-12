package dev.ice.utils

import dev.ice.Ice.mc
import dev.ice.data.SkyBlockData
import dev.ice.features.Listener

/**
 * SkyHanni's protections for item-based profit trackers (ItemAddManager / OwnInventoryData), shared by the trackers
 * that count by the inventory or by "[Sacks]" messages (Fishing, Slayer):
 *  - nothing for 3 s after a world change (the inventory is still being sent);
 *  - "Moved 10 Wheat from your Sacks to your inventory." (/gfs): that item for 2 s;
 *  - "You picked up N items from your item stash!": everything for 2 s;
 *  - an Archfiend Dice roll: the dice for 1.5 s;
 *  - sacks: nothing while a Sack menu is open and 10 s after it closes; an item you Supercrafted (it goes to the
 *    sacks) for 30 s.
 * Menus, crafting and dropped items are handled by [DropGuard].
 */
object ItemGainGuard : Listener {
    private val gfs = Regex("^Moved ([\\d,]+) (.+?) from your Sacks to your inventory\\.?$")
    private val stash = Regex("^You picked up [\\d,]+ items? from your (?:item |material )?stash!?.*$", RegexOption.IGNORE_CASE)
    private val supercraft = Regex("^You Supercrafted (.+?)(?: x[\\d,]+)?!$")
    private val dice = Regex("^Your (?:High Class )?Archfiend Dice rolled a .*")

    /** Item name (lower case, "" = every item) -> ignored until. */
    private val ignored = HashMap<String, Long>()
    /** Supercrafted item name (lower case) -> when. */
    private val superCrafted = HashMap<String, Long>()
    private var worldAt = 0L
    private var sackMenuAt = 0L

    private fun ignore(name: String, ms: Long) {
        ignored[name.lowercase()] = now() + ms
    }

    override fun onChat(message: String) {
        val clean = SkyBlockData.stripColor(message).trim()
        gfs.matchEntire(clean)?.let { ignore(it.groupValues[2].trim(), 2_000); return }
        if (stash.matches(clean)) return ignore("", 2_000)
        supercraft.matchEntire(clean)?.let { superCrafted[it.groupValues[1].trim().lowercase()] = now(); return }
        if (dice.matches(clean)) {
            ignore("Archfiend Dice", 1_500)
            ignore("High Class Archfiend Dice", 1_500)
        }
    }

    override fun onWorldChange() {
        worldAt = now()
    }

    override fun onTick(ticks: Int) {
        val title = mc.gui.screen()?.title?.string ?: return
        if (title.contains("Sack")) sackMenuAt = now()
    }

    /** A gain of [name] in the inventory isn't a drop right now. */
    fun inventoryGainIgnored(name: String): Boolean {
        val t = now()
        if (t - worldAt < 3_000) return true
        ignored.values.removeIf { it < t }
        return ignored.containsKey("") || ignored.containsKey(name.lowercase())
    }

    /** "[Sacks] +N [name]" isn't a drop right now. */
    fun sackGainIgnored(name: String): Boolean {
        val t = now()
        if (t - worldAt < 3_000 || t - sackMenuAt < 10_000) return true
        superCrafted.values.removeIf { t - it > 30_000 }
        return superCrafted.containsKey(name.lowercase())
    }
}
