package dev.ice.data

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Jacob's Farming Contests and Harvest Feast crops, from the same public eliteskyblock.com API SkyHanni uses
 * (EliteDevApi: /contests/at/now and /harvest-feast/current). Fetched in the background, no key needed.
 */
object FarmingEventsData {
    private const val CONTESTS_URL = "https://api.eliteskyblock.com/contests/at/now"
    private const val FEAST_URL = "https://api.eliteskyblock.com/harvest-feast/current"
    private const val RETRY = 10 * 60_000L

    // ---------------- SkyBlock time (SkyHanni SkyBlockTime) ----------------

    const val EPOCH = 1559829300000L
    const val YEAR = 124 * 60 * 60 * 1000L
    const val MONTH = YEAR / 12
    const val CONTEST_LENGTH = 20 * 60_000L

    fun sbYear(millis: Long = System.currentTimeMillis()) = ((millis - EPOCH) / YEAR).toInt()

    /** 1-12 */
    fun sbMonth(millis: Long = System.currentTimeMillis()) = (((millis - EPOCH) % YEAR) / MONTH).toInt() + 1

    /** Real time when the given SkyBlock month starts (month 13 = next year). */
    fun monthStart(year: Int, month: Int) = EPOCH + year * YEAR + (month - 1) * MONTH

    // ---------------- Jacob's contests ----------------

    class Contest(val start: Long, val crops: List<String>) {
        val end get() = start + CONTEST_LENGTH
    }

    @Volatile var contests: List<Contest> = emptyList()
        private set
    @Volatile private var contestsYear = -1
    @Volatile private var contestsComplete = false
    @Volatile private var lastContestFetch = 0L

    // ---------------- Harvest Feast ----------------

    class Feast(
        val year: Int,
        val month: Int,
        val current: List<String>,
        /** crop -> real time (ms) when it is in season next, null = out of season until the next Feast. */
        val next: Map<String, Long?>,
        val isGrandFeast: Boolean,
    )

    @Volatile var feast: Feast? = null
        private set
    @Volatile private var lastFeastFetch = 0L

    @Volatile var lastError: String? = null
        private set

    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build()

    /** Called every second while a display needs the data. */
    fun tick(wantContests: Boolean, wantFeast: Boolean) {
        val now = System.currentTimeMillis()
        if (wantContests) {
            val stale = contestsYear != sbYear(now) || !contestsComplete || contests.none { it.end > now }
            if (stale && now - lastContestFetch > RETRY) {
                lastContestFetch = now
                fetch(CONTESTS_URL, "ICE-Contests", ::readContests)
            }
        }
        if (wantFeast && feastOutdated() && now - lastFeastFetch > RETRY) {
            lastFeastFetch = now
            fetch(FEAST_URL, "ICE-Feast", ::readFeast)
        }
    }

    private fun fetch(url: String, thread: String, read: (JsonObject) -> Unit) {
        Thread({
            try {
                val request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "ICE-Mod")
                    .GET().build()
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() != 200) error("HTTP ${response.statusCode()}")
                read(JsonParser.parseString(response.body()).asJsonObject)
                lastError = null
            } catch (e: Throwable) {
                lastError = e.javaClass.simpleName + (e.message?.let { ": $it" } ?: "")
            }
        }, thread).apply { isDaemon = true }.start()
    }

    /** EliteContestsResponse: {"year", "count", "complete", "contests": {"<unix seconds>": ["Wheat", ...]}} */
    private fun readContests(root: JsonObject) {
        val list = mutableListOf<Contest>()
        root.getAsJsonObject("contests")?.entrySet()?.forEach { (time, crops) ->
            val seconds = time.toLongOrNull() ?: return@forEach
            val names = crops.asJsonArray.map { it.asString }
            if (names.size == 3) list += Contest(seconds * 1000, names)
        }
        contests = list.sortedBy { it.start }
        contestsYear = runCatching { root.get("year").asInt }.getOrDefault(sbYear())
        contestsComplete = runCatching { root.get("complete").asBoolean }.getOrDefault(list.isNotEmpty())
    }

    /** EliteFeastData: {"year", "month", "complete", "current": [...], "next": {"Wheat": <unix seconds>|null}, "isGrandFeast"} */
    private fun readFeast(root: JsonObject) {
        val complete = runCatching { root.get("complete").asBoolean }.getOrDefault(false)
        val current = root.getAsJsonArray("current")?.map { it.asString }.orEmpty()
        if (!complete || current.isEmpty()) return
        val next = root.getAsJsonObject("next")?.entrySet()?.associate { (crop, value) ->
            crop to (if (value == null || value.isJsonNull) null else runCatching { value.asLong * 1000 }.getOrNull())
        }.orEmpty()
        feast = Feast(
            root.get("year").asInt, root.get("month").asInt, current, next,
            runCatching { root.get("isGrandFeast").asBoolean }.getOrDefault(false),
        )
    }

    // ---------------- Feast logic (SkyHanni HarvestFeastManager / EliteFeastData) ----------------

    /** Data from this or the previous SkyBlock month is fine (SkyHanni isOutdated). */
    fun feastOutdated(): Boolean {
        val data = feast ?: return true
        return data.year < sbYear() || data.month < sbMonth() - 1 || data.current.isEmpty()
    }

    /** A feast is running (SkyHanni isDataAvailable): Early Summer to Late Summer (months 7-9) or a Grand Feast. */
    fun feastActive(): Boolean {
        val data = feast
        val month = sbMonth()
        return month in 7..9 || (data != null && !feastOutdated() && (data.isGrandFeast || data.month !in 7..9))
    }

    private fun monthEnd(): Long = monthStart(sbYear(), sbMonth() + 1)

    /**
     * Crops in season now (EliteFeastData.getCurrentCrops): once a "next" group's time has passed,
     * the newest such group of 4 crops is in season, otherwise the crops read when the data was submitted.
     */
    fun currentCrops(): List<String> {
        val data = feast ?: return emptyList()
        val now = System.currentTimeMillis()
        val newest = data.next.entries.filter { it.value != null && it.value!! <= now }
            .groupBy { it.value!! }.maxByOrNull { it.key }?.value
        if (newest != null && newest.size == 4) return newest.map { it.key }
        return data.current
    }

    /** Time until the in-season crops change (EliteFeastData.getActiveDuration). */
    fun currentEnds(): Long {
        val data = feast ?: return monthEnd()
        val now = System.currentTimeMillis()
        return data.next.values.filterNotNull().filter { it > now }.minOrNull() ?: monthEnd()
    }

    /** The next group of crops and when it starts, or null. */
    fun nextCrops(): Pair<Long, List<String>>? {
        val data = feast ?: return null
        val now = System.currentTimeMillis()
        val group = data.next.entries.filter { it.value != null && it.value!! > now }
            .groupBy { it.value!! }.minByOrNull { it.key } ?: return null
        return group.key to group.value.map { it.key }
    }
}
