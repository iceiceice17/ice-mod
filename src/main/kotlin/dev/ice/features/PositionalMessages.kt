package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.PosMessage
import dev.ice.data.SkyBlockData
import dev.ice.utils.Chat
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Dungeons -> Pos Messages (port of Odin's old Positional Messages, /posmsg -> /ice posmsg):
 * sends "/pc <message>" once (per world) when you get near a position ("at": within a distance of x y z)
 * or inside a box ("in": x y z to x2 y2 z2), after a delay in ticks. "send false" = only drawn, never sent.
 * The positions are drawn (depth tested): a cylinder for "at", a wire box for "in", with the message above.
 */
object PositionalMessages : Listener {
    private val config get() = Config.data.dungeons.posMessages

    private fun active() = config.enabled && (!config.onlyDungeons || SkyBlockData.currentIsland.equals("Catacombs", ignoreCase = true))

    /** Messages already sent in this world. */
    private val sent = HashSet<PosMessage>()
    /** Messages waiting for their delay (ticks left). */
    private val scheduled = ArrayList<Pair<PosMessage, Int>>()

    fun center(m: PosMessage): Vec3 = Vec3((m.x + (m.x2 ?: m.x)) / 2, (m.y + (m.y2 ?: m.y)) / 2, (m.z + (m.z2 ?: m.z)) / 2)

    fun box(m: PosMessage): AABB? {
        val x2 = m.x2 ?: return null
        val y2 = m.y2 ?: return null
        val z2 = m.z2 ?: return null
        return AABB(m.x, m.y, m.z, x2, y2, z2)
    }

    /** What HitboxRenderer draws now (empty = nothing). */
    fun shown(): List<PosMessage> = if (active() && config.showPositions) config.messages else emptyList()

    override fun onTick(ticks: Int) {
        if (scheduled.isNotEmpty()) {
            val iterator = scheduled.listIterator()
            while (iterator.hasNext()) {
                val (message, left) = iterator.next()
                if (left <= 0) {
                    iterator.remove()
                    message.message?.let { text -> Meow.bySelf { mc.player?.connection?.sendCommand("pc $text") } }
                } else {
                    iterator.set(message to left - 1)
                }
            }
        }
        if (!active()) return
        val player = mc.player ?: return
        for (m in config.messages) {
            if (!m.send || m in sent) continue
            val inside = box(m)?.contains(player.position())
                ?: m.distance?.let { d -> player.distanceToSqr(m.x, m.y, m.z) <= d * d }
                ?: false
            if (!inside) continue
            sent += m
            scheduled += m to m.delay.coerceAtLeast(0)
        }
    }

    override fun onWorldChange() {
        sent.clear()
        scheduled.clear()
    }

    // ---------------- /ice posmsg ----------------

    val colors = linkedMapOf(
        "darkblue" to 0xFF0000AA.toInt(), "darkgreen" to 0xFF00AA00.toInt(), "darkaqua" to 0xFF00AAAA.toInt(),
        "darkred" to 0xFFAA0000.toInt(), "darkpurple" to 0xFFAA00AA.toInt(), "gold" to 0xFFFFAA00.toInt(),
        "gray" to 0xFFAAAAAA.toInt(), "darkgray" to 0xFF555555.toInt(), "blue" to 0xFF5555FF.toInt(),
        "green" to 0xFF55FF55.toInt(), "aqua" to 0xFF55FFFF.toInt(), "red" to 0xFFFF5555.toInt(),
        "lightpurple" to 0xFFFF55FF.toInt(), "yellow" to 0xFFFFFF55.toInt(), "white" to 0xFFFFFFFF.toInt(),
        "black" to 0xFF000000.toInt(),
    )

    private fun fmt(d: Double) = if (d == Math.floor(d)) d.toLong().toString() else d.toString()

    fun addAt(x: Double, y: Double, z: Double, delay: Int, distance: Double, color: String, send: Boolean, message: String) {
        if (config.messages.any { it.message == message }) return Chat.error("A message \"$message\" already exists.")
        val argb = colors[color.lowercase()] ?: return Chat.error("Unknown color $color")
        config.messages += PosMessage().also {
            it.x = x; it.y = y; it.z = z; it.delay = delay; it.distance = distance; it.color = argb; it.send = send; it.message = message
        }
        Config.save()
        Chat.send("§aMessage \"$message\" added at ${fmt(x)}, ${fmt(y)}, ${fmt(z)}, with ${delay}t delay, triggered up to ${fmt(distance)} blocks away.")
    }

    fun addIn(x: Double, y: Double, z: Double, x2: Double, y2: Double, z2: Double, delay: Int, color: String, send: Boolean, message: String) {
        if (config.messages.any { it.message == message }) return Chat.error("A message \"$message\" already exists.")
        val argb = colors[color.lowercase()] ?: return Chat.error("Unknown color $color")
        config.messages += PosMessage().also {
            it.x = x; it.y = y; it.z = z; it.x2 = x2; it.y2 = y2; it.z2 = z2; it.delay = delay; it.color = argb; it.send = send; it.message = message
        }
        Config.save()
        Chat.send("§aMessage \"$message\" added in ${fmt(x)}, ${fmt(y)}, ${fmt(z)}, ${fmt(x2)}, ${fmt(y2)}, ${fmt(z2)}, with ${delay}t delay.")
    }

    fun remove(message: String) {
        val removed = config.messages.count { it.message.equals(message.trim(), ignoreCase = true) }
        if (removed == 0) return Chat.error("Message not found. Messages: ${config.messages.joinToString { "\"${it.message}\"" }}")
        config.messages.removeAll { it.message.equals(message.trim(), ignoreCase = true) }
        Config.save()
        Chat.send("§aRemoved $removed Positional Message(s): \"${message.trim()}\"")
    }

    fun clear() {
        config.messages.clear()
        Config.save()
        Chat.send("§aCleared list")
    }

    fun list() {
        if (config.messages.isEmpty()) return Chat.send("§7Positional Message list is empty!")
        Chat.send("§bPositional Message list:")
        config.messages.forEachIndexed { i, m ->
            val where = if (m.x2 != null) "in ${fmt(m.x)}, ${fmt(m.y)}, ${fmt(m.z)} - ${fmt(m.x2!!)}, ${fmt(m.y2!!)}, ${fmt(m.z2!!)}"
            else "at ${fmt(m.x)}, ${fmt(m.y)}, ${fmt(m.z)} (${fmt(m.distance ?: 0.0)} blocks)"
            Chat.send("§7${i + 1}: §f$where§7, ${m.delay}t, send=${m.send}, §f\"${m.message}\"")
        }
    }
}
