package dev.ice.utils

/**
 * Profit trackers that count items by the inventory difference: an item you drop (Q, or dragged out of your own
 * inventory) and pick up again must not count twice. What left the inventory is remembered for [windowMs];
 * a later gain of the same item is taken from it first.
 */
class DropGuard(private val windowMs: Long = 300_000) {
    private val lost = HashMap<String, Pair<Long, Long>>()

    fun lost(key: String, amount: Long) {
        if (amount <= 0) return
        val now = System.currentTimeMillis()
        val old = lost[key]?.takeIf { now - it.second <= windowMs }?.first ?: 0L
        lost[key] = (old + amount) to now
    }

    /** Returns how much of [amount] is really new. */
    fun consume(key: String, amount: Long): Long {
        val (pending, time) = lost[key] ?: return amount
        if (System.currentTimeMillis() - time > windowMs) {
            lost.remove(key)
            return amount
        }
        val used = minOf(pending, amount)
        if (pending - used <= 0) lost.remove(key) else lost[key] = (pending - used) to time
        return amount - used
    }

    fun clear() = lost.clear()

    private var menuAt = 0L

    /**
     * Gains may be counted now: no menu open, and none in the last [MENU_GRACE] ms - an item crafted in a menu
     * (/craft, the inventory grid) often lands in the inventory right after it is closed.
     */
    fun countable(screen: net.minecraft.client.gui.screens.Screen?): Boolean {
        val now = System.currentTimeMillis()
        if (screen != null) menuAt = now
        return screen == null && now - menuAt >= MENU_GRACE
    }

    companion object {
        private const val MENU_GRACE = 1_500L

        /**
         * Crafting / compacting (Super Compactor) without a menu: in the same scan the ingredient went away and the
         * result appeared - "Mango" / MANGO -> "Enchanted Mango" / ENCHANTED_MANGO (the result's name contains the
         * ingredient's). Returns the results: their gain isn't a drop. Unrelated gains (a real drop while eating
         * something) still count.
         */
        fun crafted(previous: Map<String, Int>, counts: Map<String, Int>): Set<String> {
            val lost = previous.filter { (k, before) -> (counts[k] ?: 0) < before }.keys
            if (lost.isEmpty()) return emptySet()
            return counts.filter { (k, now) -> now > (previous[k] ?: 0) }.keys
                .filterTo(HashSet()) { gained -> lost.any { it != gained && gained.contains(it, ignoreCase = true) } }
        }

        /** Items leave the inventory by dropping only with no menu or your own inventory open (not chests / NPCs). */
        fun canDrop(screen: net.minecraft.client.gui.screens.Screen?) =
            screen == null || screen is net.minecraft.client.gui.screens.inventory.InventoryScreen ||
                screen is net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen
    }
}
