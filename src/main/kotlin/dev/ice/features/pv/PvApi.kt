package dev.ice.features.pv

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.features.Updater
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.CompletableFuture

/**
 * Profile viewer (personal build only, -Pice_pv=true): asks the own Cloudflare Worker (Misc -> Profile Viewer),
 * which holds the Hypixel key. The mod never has the key; the Worker only answers with the right ICE_TOKEN.
 */
object PvApi {
    val enabled get() = Updater.pvBuild

    private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build() }

    class PvException(message: String) : Exception(message)

    private fun get(path: String): CompletableFuture<JsonObject> {
        val base = Config.data.pv.workerUrl.trim().trimEnd('/')
        if (base.isEmpty()) return CompletableFuture.failedFuture(PvException("Set the Worker URL in Misc -> Profile Viewer"))
        val request = HttpRequest.newBuilder(URI.create(base + path))
            .timeout(Duration.ofSeconds(15))
            .header("User-Agent", "ICE/${Updater.currentVersion}")
            .header("X-ICE-Token", Config.data.pv.token.trim())
            .GET().build()
        return client.sendAsync(request, HttpResponse.BodyHandlers.ofString()).thenApply { r ->
            val body = runCatching { JsonParser.parseString(r.body()).asJsonObject }.getOrNull()
            if (r.statusCode() != 200 || body == null) {
                val cause = body?.get("cause")?.asString ?: "HTTP ${r.statusCode()}"
                throw PvException(cause)
            }
            body
        }
    }

    /**
     * Name -> (name, uuid without dashes). First on this PC (tab list, then Mojang - Mojang often refuses Cloudflare's
     * servers), only then through the Worker.
     */
    fun uuid(name: String): CompletableFuture<Pair<String, String>> {
        val result = CompletableFuture<Pair<String, String>>()
        dev.ice.features.BlockedPlayers.uuidOf(name) { uuid ->
            if (uuid != null) {
                // The name as written in the game ("oneuno" -> "OneUno"): always from Mojang by the UUID
                CompletableFuture.supplyAsync {
                    runCatching {
                        val id = java.util.UUID.fromString(uuid.replaceFirst(Regex("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})"), "$1-$2-$3-$4-$5"))
                        mc.services().sessionService().fetchProfile(id, false)?.profile()?.name()
                    }.getOrNull() ?: name
                }.thenAccept { result.complete(it to uuid) }
            } else {
                get("/uuid/" + URLEncoder.encode(name, Charsets.UTF_8))
                    .thenApply { it.get("name").asString to it.get("uuid").asString }
                    .whenComplete { v, e -> if (v != null) result.complete(v) else result.completeExceptionally(e) }
            }
        }
        return result
    }

    fun profile(name: String, profileName: String? = null): CompletableFuture<PvProfile> =
        uuid(name).thenCompose { (realName, uuid) ->
            get("/profiles/$uuid").thenApply { root ->
                PvParser.parse(root, uuid, realName, profileName) ?: throw PvException("$realName has no SkyBlock profiles")
            }
        }

    /** /pv [name]: opens the viewer (own name when empty). */
    fun open(name: String?) {
        val target = name?.trim()?.takeIf { it.isNotEmpty() } ?: mc.player?.gameProfile?.name ?: return
        // Opened from chat: the chat screen closes this tick, so open on the next one
        mc.execute { mc.gui.setScreen(dev.ice.gui.PvScreen(target)) }
    }
}
