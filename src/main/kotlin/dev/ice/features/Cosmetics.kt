package dev.ice.features

import com.google.gson.JsonParser
import dev.ice.Ice.mc
import dev.ice.config.Config
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.time.Duration
import java.util.UUID

/**
 * Misc -> Cosmetics: players listed in cosmetics.json on the ICE site are drawn as a vanilla mob (CosmeticModels)
 * (only for people with ICE and this option on - client-side, nobody else sees it).
 *
 * cosmetics.json: {"version": 2, "players": {"<uuid>": {"name": "Icedhtut", "model": "parrot", "variant": "red",
 * "baby": false, "scale": 1.0 (0.1 - 10)}}} - "model" is any vanilla mob id, "variant" its own
 * variant (cosmetic_models.txt; CosmeticModels). Downloaded when the game starts and again on joining a server at most
 * every 10 minutes; the last list is kept in config/ICE/cosmetics.json for offline starts. Only JSON is read -
 * no code, no files other than the list.
 */
object Cosmetics {
    const val DEFAULT_URL = "https://ice-hypixel.lvlaovlv36.workers.dev"
    private const val MAX_BYTES = 512 * 1024
    private const val REFRESH_MS = 10 * 60_000L

    /** Custom model: mob id, its variant, baby, scale (key = what makes the model mob, to rebuild it on change). */
    class ModelSpec(val model: String, val variant: String?, val baby: Boolean, val scale: Float) {
        val key = "$model|$variant|$baby|$scale"
    }

    private class Entry(val model: ModelSpec?)

    @Volatile
    private var players: Map<String, Entry> = emptyMap()
    @Volatile
    private var lastFetch = 0L
    @Volatile
    private var fetching = false

    private val cacheFile get() = FabricLoader.getInstance().configDir.resolve("ICE").resolve("cosmetics.json")
    private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NORMAL).build() }


    private val modelPattern = Regex("^(?:[a-z0-9_.-]+:)?[a-z0-9_./-]{1,64}$")
    private val variantPattern = Regex("^(?:[a-z0-9_.-]+:)?[A-Za-z0-9_./-]{1,64}$")

    /** Hide my cosmetics / Hide others' cosmetics (Cosmetics gear). */
    private fun shown(uuid: UUID): Boolean {
        val own = uuid == mc.player?.uuid
        return if (own) !Config.misc.cosmeticsHideOwn else !Config.misc.cosmeticsHideOthers
    }

    private fun entry(uuid: UUID): Entry? {
        if (!shown(uuid)) return null
        val map = players
        if (map.isEmpty()) return null
        return map[uuid.toString().replace("-", "")]
    }

    fun modelSpec(uuid: UUID): ModelSpec? {
        if (!Config.misc.cosmetics || !Config.misc.cosmeticsModel) return null
        return entry(uuid)?.model
    }

    fun register() {
        runCatching { if (Files.exists(cacheFile)) parse(Files.readString(cacheFile)) }
        refresh()
        ClientPlayConnectionEvents.JOIN.register { _, _, _ ->
            if (System.currentTimeMillis() - lastFetch > REFRESH_MS) refresh()
        }
    }

    /** Downloads cosmetics.json in the background (only with the option on). */
    fun refresh() {
        if (!Config.misc.cosmetics || fetching) return
        fetching = true
        lastFetch = System.currentTimeMillis()
        val base = Config.misc.cosmeticsUrl.trim().trimEnd('/').ifBlank { DEFAULT_URL }
        Thread({
            try {
                val request = HttpRequest.newBuilder(URI.create("$base/cosmetics.json"))
                    .timeout(Duration.ofSeconds(10)).header("User-Agent", "ICE-mod").GET().build()
                val response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
                if (response.statusCode() == 200 && response.body().size <= MAX_BYTES) {
                    val text = String(response.body(), Charsets.UTF_8)
                    parse(text)
                    Files.createDirectories(cacheFile.parent)
                    Files.writeString(cacheFile, text)
                }
            } catch (_: Throwable) {
            } finally {
                fetching = false
            }
        }, "ICE cosmetics").apply { isDaemon = true }.start()
    }

    private fun parse(text: String) {
        val players = JsonParser.parseString(text).asJsonObject.getAsJsonObject("players") ?: return
        val result = HashMap<String, Entry>()
        for ((key, value) in players.entrySet()) {
            val obj = value.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            fun str(k: String) = obj.get(k)?.takeIf { it.isJsonPrimitive }?.asString
            val model = str("model")?.trim()?.lowercase()?.takeIf { modelPattern.matches(it) }?.let { id ->
                val scale = obj.get("scale")?.takeIf { it.isJsonPrimitive }?.asFloat?.coerceIn(0.1f, 10f) ?: 1f
                val baby = obj.get("baby")?.takeIf { it.isJsonPrimitive }?.asBoolean ?: false
                ModelSpec(id, str("variant")?.trim()?.takeIf { variantPattern.matches(it) }, baby, scale)
            }
            if (model != null) result[key.lowercase().replace("-", "")] = Entry(model)
        }
        this.players = result
    }
}
