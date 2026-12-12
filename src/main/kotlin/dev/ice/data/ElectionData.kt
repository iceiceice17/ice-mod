package dev.ice.data

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Active mayor / minister perks, like SkyHanni ElectionApi.checkHypixelApi + Perk.isActive:
 * https://api.hypixel.net/v2/resources/skyblock/election (public, no API key).
 * Active perks = mayor.perks + mayor.minister.perk. Refreshed every 20 min (every minute while unknown).
 */
object ElectionData {
    private const val URL = "https://api.hypixel.net/v2/resources/skyblock/election"

    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

    @Volatile var activePerks: Set<String> = emptySet()
        private set
    @Volatile var mayorName: String? = null
        private set
    @Volatile var ministerName: String? = null
        private set
    @Volatile var known = false
        private set

    @Volatile private var lastUpdate = 0L
    @Volatile private var fetching = false

    fun isPerkActive(name: String) = activePerks.any { it.equals(name, ignoreCase = true) }

    /** Call every second; fetches only when needed. */
    fun tick() {
        val now = System.currentTimeMillis()
        if (fetching) return
        val interval = if (known) 20 * 60_000L else 60_000L
        if (now - lastUpdate < interval) return
        lastUpdate = now
        fetching = true
        Thread({
            try {
                load()
            } catch (_: Throwable) {
            } finally {
                fetching = false
            }
        }, "ICE-Election").apply { isDaemon = true }.start()
    }

    private fun load() {
        val request = HttpRequest.newBuilder(URI.create(URL))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "ICE-Mod")
            .GET().build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() != 200) return
        val root = JsonParser.parseString(response.body()).asJsonObject
        val mayor = root.getAsJsonObject("mayor") ?: return
        val perks = HashSet<String>()
        mayor.getAsJsonArray("perks")?.forEach { perk ->
            perk.asJsonObject.get("name")?.asString?.let { perks += it }
        }
        val minister = mayor.getAsJsonObject("minister")
        minister?.getAsJsonObject("perk")?.get("name")?.asString?.let { perks += it }
        activePerks = perks
        mayorName = mayor.get("name")?.asString
        ministerName = minister?.get("name")?.asString
        known = true
    }
}
