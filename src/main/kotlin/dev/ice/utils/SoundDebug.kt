package dev.ice.utils

import dev.ice.Ice.mc

/**
 * /ice testsounds (beta) — в течение 30 секунд пишет в чат звуки в радиусе 16 блоков (имя, громкость, высота тона, расстояние).
 * Нужно, чтобы понять, что именно сервер проигрывает (например, звуки гастов у Inferno Demonlord).
 */
object SoundDebug {
    private var until = 0L

    fun start() {
        until = System.currentTimeMillis() + 30_000
        Chat.send("§bLogging sounds for 30 seconds...")
    }

    @JvmStatic
    fun isActive(): Boolean = System.currentTimeMillis() <= until

    @JvmStatic
    fun onSound(path: String, x: Double, y: Double, z: Double, volume: Float, pitch: Float, muted: Boolean) {
        if (System.currentTimeMillis() > until) return
        val player = mc.player ?: return
        val dx = player.x - x
        val dy = player.y - y
        val dz = player.z - z
        val dist = Math.sqrt(dx * dx + dy * dy + dz * dz)
        if (dist > 16) return
        val mutedText = if (muted) " §c(muted)" else ""
        val vol = if (volume < 0) "?" else "%.2f".format(volume)
        val pit = if (pitch < 0) "?" else "%.2f".format(pitch)
        mc.execute { Chat.send("§7$path §8vol §f$vol §8pitch §f$pit §8dist §f%.1f$mutedText".format(dist)) }
    }
}
