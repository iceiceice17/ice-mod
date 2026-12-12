package dev.ice.data

import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap

/**
 * Lowest BIN prices, same source as SkyHanni (ItemPriceUtils.lowBinStatic):
 * https://api.eliteskyblock.com/resources/auctions/neu?mode=smooth - item id -> price, public, no key.
 * Refreshed every 2 minutes, only while something asks for it ([tick] is called by the Dungeon tracker).
 */
object AuctionData {
    private const val URL = "https://api.eliteskyblock.com/resources/auctions/neu?mode=smooth"
    private const val REFRESH = 2 * 60_000L

    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()
    private val lowestBins = ConcurrentHashMap<String, Double>()

    @Volatile private var lastFetch = 0L
    @Volatile private var fetching = false
    @Volatile var lastError: String? = null
        private set

    val hasPrices get() = lowestBins.isNotEmpty()

    fun lowestBin(id: String): Double? = lowestBins[id]?.takeIf { it > 0 }

    fun tick() {
        val now = System.currentTimeMillis()
        if (fetching || now - lastFetch < REFRESH) return
        lastFetch = now
        fetching = true
        Thread({
            try {
                val request = HttpRequest.newBuilder(URI.create(URL))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "ICE-Mod")
                    .GET().build()
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() != 200) error("HTTP ${response.statusCode()}")
                val root = JsonParser.parseString(response.body()).asJsonObject
                for ((id, value) in root.entrySet()) {
                    runCatching { value.asDouble }.getOrNull()?.let { lowestBins[id] = it }
                }
                lastError = null
            } catch (e: Throwable) {
                lastError = e.javaClass.simpleName + (e.message?.let { ": $it" } ?: "")
                if (lowestBins.isEmpty()) lastFetch = System.currentTimeMillis() - REFRESH + 30_000 // retry in 30 s
            } finally {
                fetching = false
            }
        }, "ICE-Auctions").apply { isDaemon = true }.start()
    }
}
