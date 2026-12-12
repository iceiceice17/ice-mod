package dev.ice.features

import com.google.gson.JsonParser
import dev.ice.config.Config
import dev.ice.utils.Chat
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
import net.fabricmc.loader.api.FabricLoader
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration

/**
 * Misc -> Updates: ICE checks the ICE site once per game start, on the first server join. The channel is part of
 * the build (ice-build.properties): ICE Beta 26.3 looks only in <site>/beta, ICE 26.3 only in <site>/release. A newer version is announced in chat with an [Update] button (or downloaded
 * right away with "Install automatically"); the jar is checked against its sha256 and saved next to the current
 * one as "<file>.download", e.g. "ice-beta-26.3-v1.0.1.jar.download" (Fabric ignores it). When the game closes a small system command waits for
 * Java to exit, deletes the old jar and renames the new one: the next start runs the new version.
 *
 * latest.json: {"version": "1.0.0", "file": "ice-beta-26.3-v1.0.0.jar", "sha256": "...", "changelog": ["...", "..."]}
 */
object Updater {
    private const val MAX_JAR = 32L * 1024 * 1024

    class Release(val version: String, val file: String, val sha256: String, val changelog: List<String>)

    @Volatile private var checked = false
    @Volatile private var available: Release? = null
    @Volatile private var downloading = false
    @Volatile private var downloaded: Path? = null
    private var hookAdded = false

    private val client by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build() }

    val currentVersion: String by lazy {
        FabricLoader.getInstance().getModContainer("ice").map { it.metadata.version.friendlyString }.orElse("0")
    }

    /** "beta" / "release" from the build. */
    val buildChannel: String by lazy {
        runCatching {
            val props = java.util.Properties()
            Updater::class.java.getResourceAsStream("/ice-build.properties")?.use { props.load(it) }
            props.getProperty("channel")?.trim()?.lowercase()
        }.getOrNull()?.takeIf { it == "beta" || it == "release" } ?: "beta"
    }

    /** Personal build with the profile viewer (-Pice_pv=true): it never updates itself (an update would remove /pv). */
    val pvBuild: Boolean by lazy {
        runCatching {
            val props = java.util.Properties()
            Updater::class.java.getResourceAsStream("/ice-build.properties")?.use { props.load(it) }
            props.getProperty("pv")?.trim()?.toBoolean()
        }.getOrNull() ?: false
    }

    private val channel get() = if (Config.misc.checkUpdates && !pvBuild) buildChannel else null

    fun register() {
        // A version downloaded last time but not swapped in (the launcher may stop the swap command): try again on exit
        runCatching {
            val current = currentJar() ?: return@runCatching
            Files.list(current.parent).use { files ->
                files.filter { it.fileName.toString().matches(Regex("^ice-.+\\.jar\\.download$")) }.toList()
            }.forEach { file ->
                // "ice-beta-26.3-v1.0.1.jar.download" -> 1.0.1 (the number after the last "-v")
                val version = file.fileName.toString().removeSuffix(".jar.download").substringAfterLast("-v")
                if (compare(version, currentVersion) > 0) {
                    downloaded = file
                    addSwapHook(current, file, file.resolveSibling(file.fileName.toString().removeSuffix(".download")))
                } else {
                    Files.deleteIfExists(file)
                }
            }
        }
        ClientPlayConnectionEvents.JOIN.register { _, _, _ ->
            if (!checked && channel != null) {
                checked = true
                Thread({ check(manual = false) }, "ICE updater").apply { isDaemon = true }.start()
            }
        }
    }

    /** /ice update: check now, or install the found version. */
    fun command() {
        val release = available
        when {
            downloaded != null -> Chat.send("§aICE ${release?.version} is downloaded - restart the game to use it.")
            release != null -> download(release)
            channel == null -> Chat.send("§7Update check is off (Misc -> Updates).")
            else -> {
                Chat.send("§7Checking for updates...")
                Thread({ check(manual = true) }, "ICE updater").apply { isDaemon = true }.start()
            }
        }
    }

    private fun base() = Config.misc.cosmeticsUrl.trim().trimEnd('/').ifBlank { Cosmetics.DEFAULT_URL }

    private fun check(manual: Boolean) {
        val ch = channel ?: return
        try {
            val request = HttpRequest.newBuilder(URI.create("${base()}/$ch/latest.json"))
                .timeout(Duration.ofSeconds(15)).header("User-Agent", "ICE-mod/$currentVersion").GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            if (response.statusCode() != 200) {
                if (manual) onMain { Chat.error("Couldn't check for updates (HTTP ${response.statusCode()}).") }
                return
            }
            val o = JsonParser.parseString(response.body()).asJsonObject
            val release = Release(
                o.get("version").asString.trim(),
                o.get("file").asString.trim(),
                o.get("sha256")?.asString?.trim()?.lowercase().orEmpty(),
                o.getAsJsonArray("changelog")?.map { it.asString }.orEmpty(),
            )
            // Only a plain jar name in the same folder (no paths from the site)
            if (!Regex("^[A-Za-z0-9._+-]{1,80}\\.jar$").matches(release.file) || release.sha256.length != 64) return
            if (compare(release.version, currentVersion) <= 0) {
                if (manual) onMain { Chat.send("§aICE $currentVersion is the newest ${ch} version.") }
                return
            }
            available = release
            onMain { announce(release) }
            if (Config.misc.autoInstallUpdates) download(release)
        } catch (e: Throwable) {
            if (manual) onMain { Chat.error("Couldn't check for updates: ${e.message}") }
        }
    }

    private fun announce(release: Release) {
        Chat.send("§bICE §e${release.version} §bis available §7(you have $currentVersion)")
        for (line in release.changelog.take(8)) Chat.raw(" §8- §7$line")
        if (!Config.misc.autoInstallUpdates) {
            val button = Component.literal("§a§l[Update]").withStyle { s ->
                s.withClickEvent(ClickEvent.RunCommand("/ice update"))
                    .withHoverEvent(HoverEvent.ShowText(Component.literal("Download ICE ${release.version}; it is used after a restart")))
            }
            Minecraft.getInstance().gui.hud.chat.addClientSystemMessage(Component.literal(" ").append(button))
        }
    }

    private fun download(release: Release) {
        if (downloading || downloaded != null) return
        val current = currentJar() ?: run { onMain { Chat.error("Can't find the ICE jar to update.") }; return }
        downloading = true
        onMain { Chat.send("§7Downloading ICE ${release.version}...") }
        Thread({
            try {
                val target = current.resolveSibling(release.file + ".download")
                val request = HttpRequest.newBuilder(URI.create("${base()}/${channel ?: "release"}/${release.file}"))
                    .timeout(Duration.ofSeconds(60)).header("User-Agent", "ICE-mod/$currentVersion").GET().build()
                val response = client.send(request, HttpResponse.BodyHandlers.ofByteArray())
                val bytes = response.body()
                if (response.statusCode() != 200 || bytes.size > MAX_JAR) error("HTTP ${response.statusCode()}")
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                if (hash != release.sha256) error("the file is damaged (hash mismatch)")
                Files.write(target, bytes)
                downloaded = target
                addSwapHook(current, target, current.resolveSibling(release.file))
                onMain { Chat.send("§aICE ${release.version} downloaded - it will be used after you restart the game.") }
            } catch (e: Throwable) {
                onMain { Chat.error("Update failed: ${e.message}") }
            } finally {
                downloading = false
            }
        }, "ICE updater").apply { isDaemon = true }.start()
    }

    /** The jar ICE runs from (null in a dev environment, where it's a folder). */
    private fun currentJar(): Path? = FabricLoader.getInstance().getModContainer("ice").orElse(null)
        ?.origin?.paths?.firstOrNull()?.takeIf { Files.isRegularFile(it) && it.toString().endsWith(".jar") }

    /**
     * On exit: a detached system command waits ~3 s for the game to close (the running jar is locked on Windows),
     * then deletes the old jar and renames the downloaded one.
     */
    private fun addSwapHook(old: Path, downloaded: Path, final: Path) {
        if (hookAdded) return
        hookAdded = true
        Runtime.getRuntime().addShutdownHook(Thread {
            runCatching {
                val windows = System.getProperty("os.name").lowercase().contains("win")
                val command = if (windows) {
                    listOf("cmd", "/c", "ping -n 4 127.0.0.1 >nul & del /f /q \"$old\" & move /y \"$downloaded\" \"$final\"")
                } else {
                    listOf("sh", "-c", "sleep 3; rm -f \"$old\"; mv -f \"$downloaded\" \"$final\"")
                }
                ProcessBuilder(command).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()
            }
        })
    }

    /** 4.3.10 > 4.3.9; extra text after the numbers is ignored. */
    private fun compare(a: String, b: String): Int {
        fun parts(v: String) = v.split('.', '-', '+').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    private fun onMain(block: () -> Unit) = Minecraft.getInstance().execute { runCatching(block) }
}
