package dev.ice.data

import dev.ice.config.TrackedItem

/** Items no profit tracker counts (e.g. Miria's Coupon from side quests). */
object ProfitIgnore {
    private val names = setOf("miria's coupon", "miria’s coupon")

    fun ignored(name: String) = SkyBlockData.stripColor(name).trim().lowercase() in names

    /** The tracked entry of [name]; an ignored item gets a throwaway entry that is never saved. */
    fun track(items: MutableMap<String, TrackedItem>, name: String): TrackedItem =
        if (ignored(name)) TrackedItem() else items.getOrPut(name) { TrackedItem() }

    /** Drops ignored items counted before (on load). */
    fun purge(items: MutableMap<String, TrackedItem>) {
        items.keys.removeIf { ignored(it) }
    }
}
