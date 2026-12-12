package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.ChatCommandsConfig
import dev.ice.config.Config
import dev.ice.data.PartyTracker
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.ConcurrentHashMap

/**
 * Chat Commands, ported from Odin (ChatCommands): "!command" in party / guild / private / co-op chat.
 * Answers go back to the same chat (pc / gc / msg <name> / cc); party actions run /party commands.
 * Not ported: !racism, !odin, !help. Added: !inv only with a name in party chat, !block / !unblock (yours only).
 * Everything is sent as commands, after [ChatCommandsConfig.delay] ms.
 */
object ChatCommands : Listener {
    private val config: ChatCommandsConfig get() = Config.data.chatCommands

    enum class Channel { PARTY, GUILD, PRIVATE, COOP }

    // Odin messageRegex (one per channel, colors removed)
    private val partyMessage = Regex("^Party > (?:\\[[^]]*] )?(\\w{1,16})[^:]*: ?(.+)$")
    private val guildMessage = Regex("^Guild > (?:\\[[^]]*] )?(\\w{1,16})(?: \\[[^]]*])?: ?(.+)$")
    private val privateMessage = Regex("^From (?:\\[[^]]*] )?(\\w{1,16}): ?(.+)$")
    private val coopMessage = Regex("^Co-op > (?:\\[[^]]*] )?(\\w{1,16})[^:]*: ?(.+)$")

    /** Odin endRunRegex: end of a dungeon run, for !dt. */
    private val endRun = Regex("^ {29}> EXTRA STATS <|^\\[NPC] Elle: Good job everyone\\. A hard fought battle come to an end\\. Let's get out of here before we run into any more trouble!$")

    /** All commands with their switch name (shown in the settings). */
    val commands = linkedMapOf(
        "warp" to "Warp (!warp, !w)",
        "allinvite" to "Allinvite (!allinv, !ai)",
        "mute" to "Mute (!mute, !unmute)",
        "disband" to "Disband (!disband, !nuke)",
        "pt" to "Party transfer (!pt, !ptme, !transfer)",
        "promote" to "Promote (!promote)",
        "demote" to "Demote (!demote)",
        "kick" to "Kick (!kick, !k)",
        "kickoffline" to "Kick Offline (!kickoffline, !ko)",
        "queue" to "Queue instance (!f1-7, !m1-7, !t1-5)",
        "reinvite" to "Reinvite (!reinvite)",
        "dt" to "DT reminder (!dt, !undt)",
        "invite" to "Invite (!inv)",
        "coords" to "Coords (!coords)",
        "boop" to "Boop (!boop)",
        "cf" to "Coinflip (!cf)",
        "8ball" to "Eightball (!8ball)",
        "dice" to "Dice (!dice)",
        "ping" to "Ping (!ping)",
        "tps" to "TPS (!tps)",
        "fps" to "FPS (!fps)",
        "time" to "Time (!time)",
        "location" to "Location (!location)",
        "holding" to "Holding (!holding)",
    )

    private val eightBall = listOf(
        "It is certain", "It is decidedly so", "Without a doubt", "Yes definitely", "You may rely on it",
        "As I see it, yes", "Most likely", "Outlook good", "Yes", "Signs point to yes", "Reply hazy try again",
        "Ask again later", "Better not tell you now", "Cannot predict now", "Concentrate and ask again",
        "Don't count on it", "My reply is no", "My sources say no", "Outlook not so good", "Very doubtful",
    )

    private val floors = listOf("ONE", "TWO", "THREE", "FOUR", "FIVE", "SIX", "SEVEN")
    private val kuudra = listOf("NORMAL", "HOT", "BURNING", "FIERY", "INFERNAL")

    private fun enabled(command: String) = config.commands[command] ?: true

    // ---------------- Scheduling (delay) ----------------

    private class Task(val at: Long, val action: () -> Unit)

    private val tasks = ArrayList<Task>()

    private fun later(ms: Long, action: () -> Unit) {
        tasks += Task(System.currentTimeMillis() + ms, action)
    }

    private fun send(command: String) {
        // Answers of the mod don't get Meow's " meow"
        Meow.bySelf { mc.player?.connection?.sendCommand(command) }
    }

    override fun onTick(ticks: Int) {
        // Odin ServerUtils: the ping is measured all the time (every 2 s) while !ping can be answered
        val c = config
        if ((c.party || c.guild || c.privateChat || c.coop) && enabled("ping")) ServerPing.tick(ticks)
        if (tasks.isEmpty()) return
        val now = System.currentTimeMillis()
        val due = tasks.filter { it.at <= now }
        if (due.isEmpty()) return
        tasks.removeAll(due.toSet())
        due.forEach { runCatching { it.action() } }
    }

    override fun onWorldChange() {}

    // ---------------- Chat ----------------

    override fun onChat(message: String) {
        val text = message.trim()
        if (endRun.containsMatchIn(message)) onRunEnd()

        val (channel, match) = when {
            config.party && partyMessage.matches(text) -> Channel.PARTY to partyMessage.matchEntire(text)
            config.guild && guildMessage.matches(text) -> Channel.GUILD to guildMessage.matchEntire(text)
            config.privateChat && privateMessage.matches(text) -> Channel.PRIVATE to privateMessage.matchEntire(text)
            config.coop && coopMessage.matches(text) -> Channel.COOP to coopMessage.matchEntire(text)
            else -> return
        }
        val sender = match?.groupValues?.get(1) ?: return
        val body = match.groupValues[2].trim()
        if (!body.startsWith("!")) return
        val words = body.drop(1).split(" ").filter { it.isNotEmpty() }
        val command = words.firstOrNull()?.lowercase() ?: return
        val args = words.drop(1)

        val self = sender.equals(mc.player?.name?.string, ignoreCase = true)
        if (command == "block" || command == "unblock") {
            // Only yours, in any chat
            if (self) blockCommand(command == "block", args.firstOrNull())
            return
        }
        if (self) {
            run(channel, sender, command, args)
            return
        }
        // Blocked players: by UUID (looked up once per name), the saved name as a fallback
        if (BlockedPlayers.isBlockedName(sender)) return
        BlockedPlayers.uuidOf(sender) { uuid ->
            if (uuid != null && BlockedPlayers.isBlocked(uuid)) return@uuidOf
            run(channel, sender, command, args)
        }
    }

    private fun run(channel: Channel, sender: String, command: String, args: List<String>) {
        val delay = config.delay.coerceIn(0, 5000).toLong()
        later(delay) { execute(channel, sender, command, args) }
    }

    private fun reply(channel: Channel, sender: String, text: String) {
        when (channel) {
            Channel.PARTY -> send("pc $text")
            Channel.GUILD -> send("gc $text")
            Channel.PRIVATE -> send("msg $sender $text")
            Channel.COOP -> send("cc $text")
        }
    }

    /** Party member whose name starts with [name] (Odin findPartyMember), else [name] itself. */
    private fun partyMember(name: String): String =
        PartyTracker.memberNames().firstOrNull { it.equals(name, ignoreCase = true) }
            ?: PartyTracker.memberNames().firstOrNull { it.startsWith(name, ignoreCase = true) }
            ?: name

    private fun execute(channel: Channel, sender: String, command: String, args: List<String>) {
        // Leader-only party actions: only when you lead the party (unknown leader: tried, Hypixel's
        // "You are not this party's leader!" then marks it as not you)
        val party = channel == Channel.PARTY
        val lead = party && PartyTracker.isLeader() != false
        val arg = args.firstOrNull()
        when (command) {
            // Party actions (party chat only)
            "warp", "w" -> if (lead && enabled("warp")) send("party warp")
            "allinvite", "allinv", "ai" -> if (lead && enabled("allinvite")) send("party settings allinvite")
            // /party mute switches the party mute on and off
            "mute", "unmute" -> if (lead && enabled("mute")) send("party mute")
            "disband", "nuke" -> if (lead && enabled("disband")) send("party disband")
            "pt", "ptme", "transfer" -> if (lead && enabled("pt")) send("party transfer " + partyMember(arg ?: sender))
            "promote" -> if (lead && enabled("promote")) send("party promote " + partyMember(arg ?: sender))
            "demote" -> if (lead && enabled("demote")) send("party demote " + partyMember(arg ?: sender))
            "kick", "k" -> if (lead && enabled("kick") && arg != null) send("p kick " + partyMember(arg))
            "kickoffline", "ko" -> if (lead && enabled("kickoffline")) send("p kickoffline")
            "reinvite", "reinv" -> if (party && enabled("reinvite")) {
                Chat.send("§aReinviting §6$sender §ain 5 seconds...")
                later(5_000) { send("p invite $sender") }
            }
            "dt", "downtime" -> if (party && enabled("dt")) {
                if (downtime.containsKey(sender)) {
                    Chat.send("§6$sender §calready has a reminder!")
                } else {
                    downtime[sender] = args.joinToString(" ").ifEmpty { "No reason given" }
                    Chat.send("§aReminder set for the end of the run!")
                }
            }
            "undt", "undowntime" -> if (party && enabled("dt")) {
                if (downtime.remove(sender) == null) Chat.send("§6$sender §chas no reminder set!") else Chat.send("§aReminder removed!")
            }

            // Invite: in private to the sender, elsewhere only with the full name (no party-member guessing)
            "invite", "inv" -> if (enabled("invite")) {
                val target = if (channel == Channel.PRIVATE) sender else arg ?: return
                invite(target)
            }

            // Answers
            "coords", "co" -> if (enabled("coords")) mc.player?.let {
                reply(channel, sender, "x: ${it.x.toInt()}, y: ${it.y.toInt()}, z: ${it.z.toInt()}")
            }
            "boop" -> if (enabled("boop")) send("boop " + (arg ?: sender))
            "cf" -> if (enabled("cf")) reply(channel, sender, if (Math.random() < 0.5) "heads" else "tails")
            "8ball" -> if (enabled("8ball")) reply(channel, sender, eightBall.random())
            "dice" -> if (enabled("dice")) reply(channel, sender, (1..6).random().toString())
            // Hypixel always shows 1 ms in the tab list: average of the last ping requests (Odin averagePing)
            "ping" -> if (enabled("ping")) ServerPing.average { ms ->
                reply(channel, sender, "Current Ping: " + (ms?.let { "${it}ms" } ?: "unknown"))
            }
            "tps" -> if (enabled("tps")) reply(channel, sender, "Current TPS: ${"%.1f".format(ServerTps.tps)}")
            "fps" -> if (enabled("fps")) reply(channel, sender, "Current FPS: ${mc.fps}")
            "time" -> if (enabled("time")) reply(channel, sender, "Current Time: " + SimpleDateFormat("yyyy-MM-dd HH:mm:ss z").format(Date()))
            "location" -> if (enabled("location")) reply(channel, sender, "Current Location: " + location())
            "holding" -> if (enabled("holding")) {
                val held = mc.player?.mainHandItem
                val name = if (held == null || held.isEmpty) "Nothing :(" else SkyBlockData.stripColor(held.hoverName.string)
                reply(channel, sender, "Holding: $name")
            }

            else -> if (lead && enabled("queue")) queue(command)
        }
    }

    /** !f1-7, !m1-7, !t1-5 -> /joininstance */
    private fun queue(command: String) {
        val number = command.drop(1).toIntOrNull() ?: return
        val instance = when (command.firstOrNull()) {
            'f' -> floors.getOrNull(number - 1)?.let { "CATACOMBS_FLOOR_$it" }
            'm' -> floors.getOrNull(number - 1)?.let { "MASTER_CATACOMBS_FLOOR_$it" }
            't' -> kuudra.getOrNull(number - 1)?.let { "KUUDRA_$it" }
            else -> null
        } ?: return
        Chat.send("§8Entering -> §e${command.uppercase()}")
        send("joininstance $instance")
    }

    private fun invite(target: String) {
        if (config.autoConfirm) {
            send("p invite $target")
            return
        }
        // Click to confirm (Odin: "Click on this message to invite X to your party!")
        val message = Component.literal("§b§lICE §8» §aClick on this message to invite §6$target §ato your party!")
            .withStyle { it.withClickEvent(ClickEvent.RunCommand("/p invite $target")) }
        mc.gui.hud.chat.addClientSystemMessage(message)
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.CHAT_COMMANDS)
    }

    private fun location(): String {
        val area = SkyBlockData.scoreboardLines.firstOrNull { it.trim().startsWith("⏣") }?.trim()?.removePrefix("⏣")?.trim()
        return area ?: SkyBlockData.currentIsland ?: "Unknown"
    }

    // ---------------- !dt ----------------

    private val downtime = LinkedHashMap<String, String>()

    private fun onRunEnd() {
        if (downtime.isEmpty()) return
        Chat.send("§eDT Reasons: " + downtime.entries.joinToString(", ") { "${it.key}: ${it.value}" })
        TitleOverlay.show("§cPlayers need DT", 2_000)
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.CHAT_COMMANDS)
        downtime.clear()
    }

    // ---------------- !block / !unblock ----------------

    private fun blockCommand(block: Boolean, name: String?) {
        if (name.isNullOrBlank()) return
        BlockedPlayers.uuidOf(name) { uuid ->
            if (uuid == null) {
                Chat.error("Couldn't find the player $name.")
                return@uuidOf
            }
            if (block) {
                BlockedPlayers.block(uuid, name)
                Chat.send("§c$name §7is blocked: their chat commands are ignored.")
            } else {
                if (BlockedPlayers.unblock(uuid)) Chat.send("§a$name §7is unblocked.") else Chat.send("§7$name isn't blocked.")
            }
        }
    }
}

/**
 * Players whose chat commands are ignored: UUID -> last known name,
 * saved in "config/ICE/Chat Commands/blocked.json". Names are turned into UUIDs from the tab list or the Mojang API.
 */
object BlockedPlayers {
    private val blocked: MutableMap<String, String> get() = Config.data.blockedPlayers
    private val cache = ConcurrentHashMap<String, String>()
    private val client: HttpClient = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build()

    fun isBlocked(uuid: String) = blocked.containsKey(uuid)

    fun isBlockedName(name: String) = blocked.values.any { it.equals(name, ignoreCase = true) }

    fun block(uuid: String, name: String) {
        blocked[uuid] = name
        Config.save()
    }

    fun unblock(uuid: String): Boolean {
        val removed = blocked.remove(uuid) != null
        if (removed) Config.save()
        return removed
    }

    /** UUID (no dashes) of [name]; [callback] runs on the game thread, with null if it can't be found. */
    fun uuidOf(name: String, callback: (String?) -> Unit) {
        val key = name.lowercase()
        cache[key]?.let { callback(it); return }
        // Same lobby: the tab list has it
        runCatching { mc.player?.connection?.getPlayerInfo(name)?.profile?.id() }.getOrNull()?.let {
            val uuid = it.toString().replace("-", "")
            cache[key] = uuid
            callback(uuid)
            return
        }
        Thread({
            val uuid = runCatching {
                val request = HttpRequest.newBuilder(URI.create("https://api.mojang.com/users/profiles/minecraft/$name"))
                    .timeout(java.time.Duration.ofSeconds(10)).GET().build()
                val response = client.send(request, HttpResponse.BodyHandlers.ofString())
                if (response.statusCode() != 200) null
                else com.google.gson.JsonParser.parseString(response.body()).asJsonObject.get("id")?.asString
            }.getOrNull()
            if (uuid != null) cache[key] = uuid
            mc.execute { callback(uuid) }
        }, "ICE-UUID").apply { isDaemon = true }.start()
    }
}

/** Server TPS for !tps (Odin ServerUtils): the server sends its time every 20 ticks. */
object ServerTps {
    private val samples = ArrayDeque<Float>()
    private var lastPacket = 0L

    @Volatile
    var tps = 20f
        private set

    /** Called from MixinClientPacketListener for every time packet. */
    @JvmStatic
    fun onTimePacket() {
        val now = System.currentTimeMillis()
        val last = lastPacket
        // The packet is handled twice (network thread, then game thread): one sample per packet
        if (last != 0L && now - last < 200) return
        lastPacket = now
        if (last == 0L) return
        val sample = (20_000f / (now - last)).coerceIn(0f, 20f)
        synchronized(samples) {
            samples.addLast(sample)
            while (samples.size > 10) samples.removeFirst()
            tps = samples.average().toFloat()
        }
    }
}

/**
 * Real ping for !ping, like Odin's ServerUtils: Hypixel's tab list latency is always 1 ms, so ping requests
 * (the packet the vanilla F3 ping chart sends) are timed. The answer is caught as it arrives from the network
 * (MixinConnection), not when the game gets to handle it - in 26.3 packets wait for the next tick, which
 * added up to ~50 ms. !ping answers the average of the last 5.
 */
object ServerPing {
    /** Request time (nanoTime) of the ping on its way, 0 = none. */
    @Volatile
    private var pending = 0L
    private val samples = ArrayDeque<Long>()
    @Volatile
    private var lastSample = 0L
    /** !ping asked before there was any sample: answered by the next pong. */
    private val waiting = ArrayList<(Long?) -> Unit>()

    private fun send() {
        val connection = mc.player?.connection ?: return
        val time = System.nanoTime()
        pending = time
        runCatching { connection.send(net.minecraft.network.protocol.ping.ServerboundPingRequestPacket(time)) }
            .onFailure { pending = 0L }
    }

    /** Every 2 s; a lost answer is given up after 5 s. */
    fun tick(ticks: Int) {
        if (ticks % 40 != 0) return
        val p = pending
        if (p != 0L && System.nanoTime() - p < 5_000_000_000L) return
        send()
    }

    /** The average ping (ms), right away if measured in the last 10 s, else after one measurement. */
    fun average(callback: (Long?) -> Unit) {
        val avg = synchronized(samples) {
            if (samples.isEmpty() || System.currentTimeMillis() - lastSample > 10_000) null else samples.average().toLong()
        }
        if (avg != null) return callback(avg)
        synchronized(waiting) { waiting += callback }
        if (pending == 0L || System.nanoTime() - pending > 5_000_000_000L) send()
        // No answer in 5 s
        Thread({
            Thread.sleep(5_000)
            val left = synchronized(waiting) { waiting.remove(callback) }
            if (left) mc.execute { callback(null) }
        }, "ICE-Ping").apply { isDaemon = true }.start()
    }

    /** Called from MixinConnection on the network thread, for every pong (also the ones of F3's own pings). */
    @JvmStatic
    fun onPong(time: Long) {
        if (time != pending || time == 0L) return
        pending = 0L
        val ms = ((System.nanoTime() - time) / 1_000_000L).coerceAtLeast(0L)
        val avg = synchronized(samples) {
            samples.addLast(ms)
            while (samples.size > 5) samples.removeFirst()
            lastSample = System.currentTimeMillis()
            samples.average().toLong()
        }
        val callbacks = synchronized(waiting) { waiting.toList().also { waiting.clear() } }
        if (callbacks.isNotEmpty()) mc.execute { callbacks.forEach { it(avg) } }
    }
}

/** First launch only: thanks + where to find the settings, 3 s after joining a world. */
object Welcome : Listener {
    private var ticksInWorld = 0

    override fun onWorldChange() {
        ticksInWorld = 0
    }

    override fun onTick(ticks: Int) {
        if (Config.data.welcomeShown) return
        if (++ticksInWorld < 60) return
        Config.data.welcomeShown = true
        Config.save()
        Chat.send("§bThanks for downloading ICE!")
        Chat.raw(" §e/ice §7- open the mod config")
        Chat.raw(" §e/ice hud §7- edit HUD positions")
    }
}
