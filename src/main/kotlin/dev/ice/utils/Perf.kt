package dev.ice.utils

/**
 * Built-in profiler for "/ice perf": for 10 seconds it sums the time each part of the mod takes
 * (tick handlers, HUD, 3D boxes, chat, menus, config saving) and prints the slowest ones.
 * When it isn't running, [measure] only checks one boolean.
 */
object Perf {
    @Volatile
    var running = false
        private set

    private var startedAt = 0L
    private val nanos = HashMap<String, Long>()
    private val calls = HashMap<String, Int>()

    inline fun <T> measure(name: String, block: () -> T): T {
        if (!running) return block()
        val start = System.nanoTime()
        try {
            return block()
        } finally {
            add(name, System.nanoTime() - start)
        }
    }

    fun add(name: String, time: Long) {
        nanos.merge(name, time, Long::plus)
        calls.merge(name, 1, Int::plus)
    }

    fun start() {
        nanos.clear()
        calls.clear()
        startedAt = System.currentTimeMillis()
        running = true
        Chat.send("§bMeasuring for 10 seconds... play as usual (where it lags).")
    }

    /** Called every tick: prints the result when the 10 seconds are over. */
    fun tick() {
        if (!running || System.currentTimeMillis() - startedAt < 10_000) return
        running = false
        val seconds = (System.currentTimeMillis() - startedAt) / 1000.0
        val total = nanos.values.sum() / 1_000_000.0 / seconds
        Chat.send("§bICE used §e${"%.2f".format(total)} ms§b per second in total. Slowest parts:")
        nanos.entries.sortedByDescending { it.value }.take(12).forEach { (name, ns) ->
            val perSecond = ns / 1_000_000.0 / seconds
            val color = when {
                perSecond >= 20 -> "§c"
                perSecond >= 5 -> "§e"
                else -> "§a"
            }
            Chat.send(" $color${"%.2f".format(perSecond)} ms/s §7$name §8(${"%.0f".format((calls[name] ?: 0) / seconds)}/s)")
        }
    }
}
