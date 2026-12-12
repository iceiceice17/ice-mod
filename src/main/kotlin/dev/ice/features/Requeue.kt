package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.render.TitleOverlay

/**
 * Dungeons / Kuudra -> Requeue (like Odin's Dungeon Queue and IQ's Auto Requeue): after a run ends, Hypixel's
 * /instancerequeue queues the same floor / tier again, however the run was entered.
 *  - end: "> EXTRA STATS <" (dungeons), "KUUDRA DOWN!" or "DEFEAT" (Kuudra);
 *  - waits until no menu / chest is open (IQ), retries after "not allowed ... as a spectator" (IQ);
 *  - "!dt" in party chat stops it, "!undt" brings it back once nobody needs downtime (Odin);
 *  - a player leaving / being kicked from the party stops it (Odin);
 *  - stopped state is cleared in the next world (the next run).
 */
object Requeue : Listener {
    private enum class Kind { DUNGEON, KUUDRA }

    private val partyDt = Regex("^Party > (?:\\[[^]]*] )?(\\w{1,16})[^:]*: ?[!.](dt|downtime|undt|undowntime)\\b.*$", RegexOption.IGNORE_CASE)
    private val dungeonEnd = Regex("^\\s*> EXTRA STATS <\\s*$")
    private val partyLeft = listOf(
        Regex("^(?:\\[[^]]*] )?(\\w{1,16}) has left the party\\.$"),
        Regex("^(?:\\[[^]]*] )?(\\w{1,16}) has been removed from the party\\.$"),
        Regex("^Kicked (?:\\[[^]]*] )?(\\w{1,16}) because they were offline\\.$"),
        Regex("^(?:\\[[^]]*] )?(\\w{1,16}) was removed from your party because they disconnected\\.$"),
    )
    private const val SPECTATOR = "You are not allowed to use that command as a spectator!"

    /** Players who asked for downtime this run. */
    private val downtime = LinkedHashSet<String>()
    /** Someone left the party this run. */
    private var leftBy: String? = null

    private var pendingKind: Kind? = null
    private var pendingAt = 0L
    /** /instancerequeue was just sent: a "spectator" answer is ours to retry. */
    private var sentAt = 0L
    private var sentKind: Kind? = null
    private var retries = 0

    private fun enabled(kind: Kind) = if (kind == Kind.DUNGEON) Config.data.dungeons.requeue.enabled else Config.data.kuudra.requeue.enabled
    private fun delayMs(kind: Kind) =
        (if (kind == Kind.DUNGEON) Config.data.dungeons.requeue.delay else Config.data.kuudra.requeue.delay).coerceIn(0, 5) * 1000L

    private fun alert(kind: Kind?) =
        if (kind == Kind.KUUDRA) Config.data.kuudra.requeue.alert else if (kind == Kind.DUNGEON) Config.data.dungeons.requeue.alert
        else Config.data.dungeons.requeue.alert || Config.data.kuudra.requeue.alert

    /** A pending requeue was stopped (or a run ended while it can't happen). */
    private fun cancelled(kind: Kind?) {
        if (alert(kind)) TitleOverlay.show("§c§lREQUEUE CANCELLED", 2000L)
    }

    private fun anyEnabled() = Config.data.dungeons.requeue.enabled || Config.data.kuudra.requeue.enabled

    override fun onChat(message: String) {
        if (!anyEnabled()) return
        val text = message.trim()

        if (text == SPECTATOR) {
            val kind = sentKind
            if (kind != null && System.currentTimeMillis() - sentAt < 5_000 && retries < 20 && !blocked()) {
                retries++
                pendingKind = kind
                pendingAt = System.currentTimeMillis() + 750
            }
            return
        }

        partyDt.matchEntire(text)?.let { m ->
            val who = m.groupValues[1]
            val undo = m.groupValues[2].lowercase().startsWith("un")
            if (undo) {
                downtime.remove(who)
            } else {
                downtime.add(who)
                pendingKind?.let { cancelled(it) }
                pendingKind = null
            }
            return
        }

        for (pattern in partyLeft) {
            val m = pattern.matchEntire(text) ?: continue
            val who = m.groupValues[1]
            if (who.equals(mc.player?.name?.string, ignoreCase = true)) return
            if (!Config.data.dungeons.requeue.disableOnLeave && !Config.data.kuudra.requeue.disableOnLeave) return
            leftBy = who
            pendingKind?.let { cancelled(it) }
            pendingKind = null
            return
        }

        when {
            dungeonEnd.matches(message) -> onRunEnd(Kind.DUNGEON)
            text == "KUUDRA DOWN!" || text == "DEFEAT" -> onRunEnd(Kind.KUUDRA)
        }
    }

    /** Requeue can't happen right now: someone needs downtime or left the party. */
    private fun blocked() = downtime.isNotEmpty() || (leftBy != null && leaveCounts())

    /** The kind of the run that is ending / pending: its own "Disable on leave/kick" decides. */
    private var currentKind: Kind? = null

    private fun leaveCounts(): Boolean {
        val kind = currentKind ?: return true
        return if (kind == Kind.DUNGEON) Config.data.dungeons.requeue.disableOnLeave else Config.data.kuudra.requeue.disableOnLeave
    }

    private fun onRunEnd(kind: Kind) {
        if (!enabled(kind) || pendingKind != null) return
        currentKind = kind
        if (blocked()) {
            cancelled(kind)
            return
        }
        val delay = delayMs(kind)
        pendingKind = kind
        pendingAt = System.currentTimeMillis() + delay
        retries = 0
    }

    fun cancel() {
        pendingKind?.let { cancelled(it) }
        pendingKind = null
    }

    override fun onTick(ticks: Int) {
        val kind = pendingKind ?: return
        if (System.currentTimeMillis() < pendingAt) return
        if (blocked()) {
            cancelled(kind)
            pendingKind = null
            return
        }
        // Like IQ: not while a chest / menu is open (it would close it)
        if (mc.gui.screen() != null) return
        val connection = mc.player?.connection ?: return
        if (mc.level == null) return
        pendingKind = null
        sentAt = System.currentTimeMillis()
        sentKind = kind
        connection.sendCommand("instancerequeue")
        if (retries == 0 && alert(kind)) TitleOverlay.show("§a§lREQUEUE", 1000L)
    }

    override fun onWorldChange() {
        // A new world = the next run (or back in a hub): an old !dt / leave no longer applies
        downtime.clear()
        leftBy = null
        pendingKind = null
        sentKind = null
    }
}
