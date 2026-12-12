package dev.ice.utils

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.SoundEntry
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.resources.sounds.SimpleSoundInstance
import net.minecraft.client.resources.sounds.SoundInstance
import net.minecraft.resources.Identifier
import net.minecraft.sounds.SoundSource
import net.minecraft.util.RandomSource
import org.lwjgl.openal.AL10
import org.lwjgl.stb.STBVorbis
import org.lwjgl.system.MemoryStack
import org.lwjgl.system.libc.LibCStdlib
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

/**
 * Alert sounds. Every alert has a key ([Alert]); /ice sound keeps a library of own sounds (.ogg files in
 * config/ICE/sounds, played straight through OpenAL) and game sounds (any Minecraft sound id with volume and pitch),
 * and each alert can pick one of them. Nothing picked = ICE's default (note block pling).
 */
object Sounds {
    const val DEFAULT_ID = "default"
    private val pling = Identifier.fromNamespaceAndPath("minecraft", "block.note_block.pling")

    /** Alerts that play a sound (key -> name shown in the picker). */
    enum class Alert(val key: String, val label: String) {
        FORTUNE_BUFF("farming.fortune", "Pest fortune buff expired"),
        PEST_COOLDOWN("farming.pestCooldown", "Pest cooldown"),
        CONTEST("farming.contest", "Farming contest warning"),
        SPRAY("farming.spray", "Spray expired"),
        PITY("mining.pity", "Pity not counting"),
        METAL_DETECTOR("mining.metal", "Metal Detector"),
        SCATHA("mining.scatha", "Scatha alerts"),
        SECTION_DONE("dungeons.section", "Section done alert"),
        HOTSPOT("fishing.hotspot", "HotSpot Finder"),
        SEA_CREATURE("fishing.seaCreature", "Sea creature alerts"),
        RARE_DROP("fishing.rareDrop", "Rare drop alerts"),
        BAIT("fishing.bait", "Bait running out"),
        SLAYER("slayer.alerts", "Slayer alerts (spawn, cocoon, Fire Pillar)"),
        TRAPPER("trapper.dead", "Trapper: mob died"),
        BEACON("foraging.beacon", "Beacon Solver"),
        LASSO("hunting.lasso", "Lasso Alert"),
        SPARKLING("safari.sparkling", "Sparkling Alert"),
        UBIK("misc.ubik", "Ubik's Cube ready"),
        CHAT_COMMANDS("chatCommands", "Chat commands (invite, DT)"),
    }

    val folder: Path get() = FabricLoader.getInstance().configDir.resolve("ICE").resolve("sounds")

    private val config get() = Config.data.sounds

    // ---------------- playing ----------------

    /** The sound picked for [alert]. */
    fun playWarning(alert: Alert) = play(config.selected[alert.key] ?: DEFAULT_ID)

    /** A library sound by id ("default" or unknown = ICE's default). */
    fun play(id: String) {
        val entry = entry(id)
        if (entry == null) playDefault() else playEntry(entry)
    }

    fun entry(id: String?): SoundEntry? = if (id == null || id == DEFAULT_ID) null else config.library.firstOrNull { it.id == id }

    fun nameOf(id: String?): String = entry(id)?.name?.ifBlank { null } ?: if (entry(id) != null) "Unnamed" else "ICE default"

    fun playDefault() {
        mc.soundManager.play(
            SimpleSoundInstance(pling, SoundSource.UI, 1f, 1f, RandomSource.create(), false, 0, SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true),
        )
    }

    fun playEntry(e: SoundEntry) {
        val volume = e.volume.coerceIn(0, 200) / 100f
        val pitch = e.pitch.coerceIn(50, 200) / 100f
        runCatching {
            when (e.type) {
                "game" -> {
                    val id = Identifier.tryParse(e.gameId.trim().lowercase()) ?: return playDefault()
                    mc.soundManager.play(
                        SimpleSoundInstance(id, SoundSource.UI, volume, pitch, RandomSource.create(), false, 0, SoundInstance.Attenuation.NONE, 0.0, 0.0, 0.0, true),
                    )
                }
                else -> if (!playFile(e.file, volume, pitch)) playDefault()
            }
        }.onFailure { playDefault() }
    }

    /** Is [id] a sound the game knows (for the editor)? */
    fun gameSoundExists(id: String): Boolean {
        val parsed = Identifier.tryParse(id.trim().lowercase()) ?: return false
        return runCatching { mc.soundManager.getSoundEvent(parsed) != null }.getOrDefault(false)
    }

    // ---------------- own .ogg files (OpenAL) ----------------

    private class Decoded(val buffer: Int, val modified: Long)

    private val buffers = HashMap<String, Decoded>()
    private val sources = ArrayList<Int>()

    /** .ogg files in the sounds folder (file names). */
    fun files(): List<String> = runCatching {
        Files.createDirectories(folder)
        Files.list(folder).use { s ->
            s.filter { Files.isRegularFile(it) && it.fileName.toString().lowercase().endsWith(".ogg") }
                .map { it.fileName.toString() }.sorted().toList()
        }
    }.getOrDefault(emptyList())

    private fun playFile(name: String, volume: Float, pitch: Float): Boolean {
        if (name.isBlank() || name.contains('/') || name.contains('\\') || name.contains("..")) return false
        val path = folder.resolve(name)
        if (!Files.isRegularFile(path)) return false
        val buffer = bufferFor(path) ?: return false
        cleanup()
        val master = runCatching { mc.options.getSoundSourceVolume(SoundSource.MASTER) }.getOrDefault(1f)
        val source = AL10.alGenSources()
        if (AL10.alGetError() != AL10.AL_NO_ERROR) return false
        AL10.alSourcei(source, AL10.AL_BUFFER, buffer)
        AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE)
        AL10.alSource3f(source, AL10.AL_POSITION, 0f, 0f, 0f)
        AL10.alSourcef(source, AL10.AL_GAIN, (volume * master).coerceIn(0f, 2f))
        AL10.alSourcef(source, AL10.AL_PITCH, pitch)
        AL10.alSourcePlay(source)
        sources += source
        return true
    }

    private fun bufferFor(path: Path): Int? {
        val key = path.fileName.toString()
        val modified = runCatching { Files.getLastModifiedTime(path).toMillis() }.getOrDefault(0L)
        buffers[key]?.let { if (it.modified == modified) return it.buffer else { stopAll(); AL10.alDeleteBuffers(it.buffer); buffers.remove(key) } }
        MemoryStack.stackPush().use { stack ->
            val channels = stack.mallocInt(1)
            val rate = stack.mallocInt(1)
            val pcm = STBVorbis.stb_vorbis_decode_filename(path.toAbsolutePath().toString(), channels, rate) ?: return null
            try {
                val format = when (channels[0]) {
                    1 -> AL10.AL_FORMAT_MONO16
                    2 -> AL10.AL_FORMAT_STEREO16
                    else -> return null
                }
                val buffer = AL10.alGenBuffers()
                AL10.alBufferData(buffer, format, pcm, rate[0])
                if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                    AL10.alDeleteBuffers(buffer)
                    return null
                }
                buffers[key] = Decoded(buffer, modified)
                return buffer
            } finally {
                LibCStdlib.free(pcm)
            }
        }
    }

    /** Frees finished sources (called on play and every second). */
    fun cleanup() {
        if (sources.isEmpty()) return
        sources.removeIf { s ->
            val done = runCatching { AL10.alGetSourcei(s, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING }.getOrDefault(true)
            if (done) runCatching { AL10.alDeleteSources(s) }
            done
        }
    }

    private fun stopAll() {
        for (s in sources) runCatching { AL10.alSourceStop(s); AL10.alDeleteSources(s) }
        sources.clear()
    }

    // ---------------- library ----------------

    fun newId(): String = UUID.randomUUID().toString().substring(0, 8)

    fun select(alert: String, id: String) {
        if (id == DEFAULT_ID) config.selected.remove(alert) else config.selected[alert] = id
        Config.save()
    }

    fun remove(e: SoundEntry) {
        config.library.remove(e)
        config.selected.entries.removeIf { it.value == e.id }
        for (rule in Config.misc.chatNotify.entries) if (rule.soundId == e.id) rule.soundId = DEFAULT_ID
        Config.save()
    }

    /** Opens the sounds folder in the system file manager. */
    fun openFolder() {
        runCatching { Files.createDirectories(folder) }
        val path = folder.toAbsolutePath().toString()
        val os = System.getProperty("os.name").lowercase()
        val command = when {
            os.contains("win") -> listOf("explorer.exe", path)
            os.contains("mac") -> listOf("open", path)
            else -> listOf("xdg-open", path)
        }
        runCatching { ProcessBuilder(command).start() }.onFailure { Chat.error("Couldn't open the folder: $path") }
    }
}
