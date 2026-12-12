package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.config.SeaCreatureConfig
import dev.ice.data.SeaCreature
import dev.ice.data.SeaCreatures
import dev.ice.data.SkyBlockData
import dev.ice.render.TitleOverlay
import dev.ice.utils.Chat
import dev.ice.utils.Sounds
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.entity.player.Player

/**
 * Fishing sea creature features (ported from Feesh, github.com/sleepy-panda/feesh, Apache-2.0):
 *  - your catch: the chat message of each sea creature ([SeaCreatures]), "It's a Double Hook!" before it;
 *    cocooned: "CAUGHT! You cocooned a X!";
 *  - Fishing QoL -> Compact SSC message: the catch message (and the double hook line) replaced by
 *    "A Lord Jawbus has spawned!" ("DOUBLE HOOK!" in front); Hide SSC message: both hidden;
 *  - Rare SSC alert: title + sound for the chosen creatures (also from party members' Feesh / SkyHanni messages);
 *    Share to party chat: "--> A LORD JAWBUS has spawned <--" (Feesh format) for the chosen creatures;
 *    Include cocooned: the same for cocooned creatures ("... was cocooned");
 *  - Sea Creature HP: HUD with the HP of the chosen creatures within 30 blocks (from their name tags);
 *  - Hide players: other players within 10 blocks of a rare creature aren't rendered;
 *  - Rare catch stats: on catching a rare creature of the alert list, the fishing time and the sea creatures it took.
 */
object SeaCreatureFeatures : HudFeature {
    private val config: SeaCreatureConfig get() = Config.data.fishing.seaCreatures

    override val label = "Sea Creature HP"
    override val position get() = config.hpPosition
    override val defaultPosition get() = SeaCreatureConfig.DEFAULT_HP_POSITION

    /** Is [name] on in [list]: only rare creatures can be (missing = on, like Feesh's defaults). */
    fun selected(list: Map<String, Boolean>, name: String) =
        (name in SeaCreatures.RARE || name in SeaCreatures.HP_EXTRA) && (list[name] ?: true)

    private fun selected(list: Map<String, Boolean>, sc: SeaCreature) = selected(list, sc.name)

    private val doubleHookMessages = setOf("It's a Double Hook!", "It's a Double Hook! Woot woot!")
    private val cocoonPattern = Regex("^CAUGHT! You cocooned (?:a|an) (?<name>.+)!$")
    private var doubleHook = false

    // ---------------- Chat ----------------

    /** ALLOW_GAME: hide the catch / double hook line (Compact or Hide); the mod still reads it. */
    fun shouldHide(clean: String): Boolean {
        if (!config.compactMessage && !config.hideMessage) return false
        val text = clean.trim()
        return text in doubleHookMessages || SeaCreatures.byCatchMessage(text) != null
    }

    override fun onChat(message: String) {
        val text = message.trim()
        if (text in doubleHookMessages) {
            doubleHook = true
            return
        }
        SeaCreatures.byCatchMessage(text)?.let { sc ->
            val dh = doubleHook && sc.doubleHookable
            doubleHook = false
            onCatch(sc, dh)
            countCatch(sc, dh)
            return
        }
        cocoonPattern.matchEntire(text)?.let { m ->
            SeaCreatures.byName(m.groups["name"]!!.value)?.let(::onCocoon)
            return
        }
        onPartyChat(text)
    }

    private fun onCatch(sc: SeaCreature, dh: Boolean) {
        if (config.compactMessage && !config.hideMessage) {
            val line = "§7${SeaCreatures.article(sc.name)} ${sc.color}§l${sc.name} §7has spawned!"
            Chat.raw(if (dh) "§b§lDOUBLE HOOK! $line" else line)
        }
        if (config.rareAlert && selected(config.alertList, sc)) {
            alert(sc.color + "§l" + sc.name + if (dh) " §c§lX2" else "", ownName())
        }
        if ((sc.name == "Nessie" && config.allChatNessie) || (sc.name == "Giant Isopod" && config.allChatIsopod)) allChat(sc, dh)
        // Carrot King isn't shared unless picked (Feesh default)
        if (config.shareParty && selected(config.shareList, sc) && (sc.name != "Carrot King" || config.shareList[sc.name] == true)) {
            val name = sc.name.uppercase()
            party(if (dh) "--> DOUBLE HOOK! $name have spawned <--" else "--> ${SeaCreatures.article(sc.name)} $name has spawned <--")
        }
    }

    private fun onCocoon(sc: SeaCreature) {
        if (!config.includeCocooned) return
        if (config.rareAlert && selected(config.alertList, sc)) alert(sc.color + "§l" + sc.name + " §ccocooned", ownName())
        if (config.shareParty && selected(config.shareList, sc)) {
            party("--> ${SeaCreatures.article(sc.name)} ${sc.name.uppercase()} was cocooned <--")
        }
    }

    // ---------------- All chat (Nessie, Giant Isopod) ----------------

    /** Like Feesh RareCatchAllChatMessage, without coordinates: "Nessie spawned | @id", Giant Isopod "at Torrhus Springs". */
    private fun allChat(sc: SeaCreature, dh: Boolean) {
        val isopod = sc.name == "Giant Isopod"
        val zone = if (isopod) "Torrhus Springs" else null
        val name = if (dh) "${sc.name} x2" else sc.name
        val what = "$name ${listOf("spawned", "appeared", "summoned").random()}" + (zone?.let { " ${listOf("at", "@").random()} $it" } ?: "")
        // Hypixel blocks the same message twice: a random id at the end
        val id = "@" + (1..6).map { (('a'..'z') + ('0'..'9')).random() }.joinToString("")
        // Without coordinates: just what spawned (and where, for the Isopod)
        Meow.bySelf { mc.player?.connection?.sendCommand("ac $what | $id") }
    }

    // ---------------- Rare catch stats ----------------

    /** Fishing time counts between catches less than this apart (longer = you weren't fishing). */
    private const val MAX_GAP_MS = 5 * 60_000L
    private var lastCatchAt = 0L

    private fun countCatch(sc: SeaCreature, dh: Boolean) {
        runCatching { FishingProfitTracker.onSeaCreature(sc.name, dh) }
        if (!config.rareStats && !config.dropStats) return
        val time = System.currentTimeMillis()
        val gap = if (lastCatchAt > 0) (time - lastCatchAt).takeIf { it in 0..MAX_GAP_MS } ?: 0L else 0L
        lastCatchAt = time
        RareDrops.onSeaCreature(sc, dh, gap)
        if (!config.rareStats) {
            Config.save()
            return
        }
        val count = if (dh) 2 else 1
        for (name in SeaCreatures.RARE) {
            if (!selected(config.alertList, name)) continue
            val p = config.rareProgress.getOrPut(name) { dev.ice.config.RareProgress() }
            p.creatures += count
            p.millis += gap
        }
        if (selected(config.alertList, sc)) {
            config.rareProgress.remove(sc.name)?.let { p ->
                Chat.send("${sc.color}§l${sc.name} §7took §f${formatTime(p.millis)} §7and §f${p.creatures} §7sea creatures")
            }
        }
        Config.save()
    }

    fun formatTime(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val sec = total % 60
        return when {
            h > 0 -> "${h}h ${m}m"
            m > 0 -> "${m}m ${sec}s"
            else -> "${sec}s"
        }
    }

    // Party members' messages: Feesh "--> A YETI has spawned <--", SkyHanni "I caught a Yeti!".
    // The "Party" word is translated with Hypixel's language setting ("Компания > ...")
    private val partyLine = Regex("^\\p{L}+ > (?:\\[[^]]+] )?(?<player>[A-Za-z0-9_]{1,16}): (?<msg>.+)$")
    private val feeshSpawn = Regex("^--> (?:A|An) (?<name>.+) has spawned.*<--$")
    // Feesh: "Two YETIs", ICE: "YETI" (older ICE: "YETIs")
    private val feeshDouble = Regex("^--> DOUBLE HOOK! (?:Two )?(?<name>.+?)s? have spawned.*<--$")
    private val feeshCocoon = Regex("^--> (?:A|An) (?<name>.+) was cocooned.*<--$")
    private val skyHanniSpawn = Regex("^(?<dh>DOUBLE HOOK: )?I caught (?:a|an) (?<name>.+)!$")
    private val skyHanniCocoon = Regex("^My (?<name>.+) has been cocooned!$")

    private fun onPartyChat(text: String) {
        if (!config.acceptParty) return
        val m = partyLine.matchEntire(text) ?: return
        val player = m.groups["player"]!!.value
        if (player.equals(ownName(), ignoreCase = true)) return
        val msg = m.groups["msg"]!!.value.trim()
        fun find(name: String) = SeaCreatures.byName(if (name == "The Sea Emperor") "The Loch Emperor" else name)
            ?.takeIf { selected(config.acceptPartyList, it) }
        feeshDouble.matchEntire(msg)?.let { r -> find(r.groups["name"]!!.value)?.let { alert(it.color + "§l" + it.name + " §c§lX2", player) }; return }
        feeshSpawn.matchEntire(msg)?.let { r -> find(r.groups["name"]!!.value)?.let { alert(it.color + "§l" + it.name, player) }; return }
        skyHanniSpawn.matchEntire(msg)?.let { r ->
            find(r.groups["name"]!!.value)?.let { alert(it.color + "§l" + it.name + if (r.groups["dh"] != null) " §c§lX2" else "", player) }
            return
        }
        if (!config.includeCocooned) return
        (feeshCocoon.matchEntire(msg) ?: skyHanniCocoon.matchEntire(msg))?.let { r ->
            find(r.groups["name"]!!.value)?.let { alert(it.color + "§l" + it.name + " §ccocooned", player) }
        }
    }

    private fun ownName() = mc.player?.gameProfile?.name() ?: ""

    private fun alert(title: String, player: String) {
        TitleOverlay.show(title, 2_500, "§7$player")
        Sounds.playWarning(dev.ice.utils.Sounds.Alert.SEA_CREATURE)
    }

    private fun party(message: String) {
        Meow.bySelf { mc.player?.connection?.sendCommand("pc $message") }
    }

    // ---------------- Name tags (HP, hide players) ----------------

    /** "[Lv600] ♆⚙♣ Lord Jawbus 69M/100M❤" -> name and the "69M/100M" part. */
    private val nameTag = Regex("^\\[Lv\\d+]\\s*[^A-Za-z]*?(?<name>[A-Za-z][A-Za-z' -]*?)\\s+(?<hp>[\\d.,]+[kKmMbB]?/[\\d.,]+[kKmMbB]?)❤(?<after>.*)$")

    /** Shuriken stuck in the mob: this icon after the HP (Hypixel's resource pack glyph, as in Feesh). */
    private const val SHURIKEN = "\uE01A"

    private val obfuscated = Regex("§k[^§]*")
    private val spaces = Regex("\\s+")

    /** Name tag text without the obfuscated parts ("§ka" around corrupted mobs' names) and colors. */
    private fun visibleText(name: Component): String {
        val parts = runCatching { name.toFlatList() }.getOrNull()
        val raw = if (parts.isNullOrEmpty()) name.string else parts.filter { !it.style.isObfuscated }.joinToString("") { it.string }
        // Inline codes: "§k" up to the next code is obfuscated too
        return SkyBlockData.stripColor(raw.replace(obfuscated, "")).trim()
    }

    /** Is [stand] a sea creature's name tag (any creature, prefixes like Corrupted / Runic allowed). */
    fun isSeaCreatureTag(stand: ArmorStand): Boolean {
        val name = stand.customName ?: return false
        if (!name.string.contains("Lv")) return false
        val text = visibleText(name)
        if (!text.startsWith("[Lv")) return false
        val m = nameTag.matchEntire(text) ?: return false
        return creature(m.groups["name"]!!.value) != null
    }

    private val variantPrefixes = setOf("corrupted", "runic", "shiny")

    /** "Corrupted Runic Titanoboa" -> the creature (prefixes dropped) and whether it's corrupted. */
    private fun creature(full: String): Triple<String, String, Boolean>? {
        var words = full.trim().split(spaces)
        var corrupted = false
        while (words.size > 1) {
            val name = words.joinToString(" ")
            SeaCreatures.byName(name)?.let { return Triple(it.name, it.color, corrupted) }
            SeaCreatures.HP_EXTRA.entries.firstOrNull { it.key.equals(name, true) }?.let { return Triple(it.key, it.value, corrupted) }
            // Variants: only known prefixes ("Corrupted ...", "Runic ...") are dropped, so land mobs such as
            // "Flaming Spider" never count as a sea creature
            if (words[0].lowercase() !in variantPrefixes) return null
            if (words[0].equals("Corrupted", true)) corrupted = true
            words = words.drop(1)
        }
        val last = words.joinToString(" ")
        SeaCreatures.byName(last)?.let { return Triple(it.name, it.color, corrupted) }
        return null
    }

    private class Tagged(
        val name: String, val color: String, val hp: String, val current: Double, val max: Double, val stand: ArmorStand,
        val corrupted: Boolean, val shuriken: Boolean,
    )

    private var tagged: List<Tagged> = emptyList()
    /** Players to hide (entity ids), refreshed every few ticks. */
    @Volatile
    private var hidden: Set<Int> = emptySet()

    private fun parseShort(text: String): Double {
        val clean = text.replace(",", "")
        val mult = when (clean.lastOrNull()?.lowercaseChar()) { 'k' -> 1e3; 'm' -> 1e6; 'b' -> 1e9; else -> 1.0 }
        return (clean.trimEnd('k', 'K', 'm', 'M', 'b', 'B').toDoubleOrNull() ?: 0.0) * mult
    }

    override fun onTick(ticks: Int) {
        // Name tags are only read on islands with sea creatures
        val needTags = (config.hpHud || config.hidePlayers) && onFishingIsland()
        if (!needTags || ticks % 5 != 0) {
            if (!needTags) { tagged = emptyList(); hidden = emptySet() }
            return
        }
        val level = mc.level ?: return
        val player = mc.player ?: return
        val list = ArrayList<Tagged>()
        for (stand in level.getEntitiesOfClass(ArmorStand::class.java, player.boundingBox.inflate(40.0)) { it.hasCustomName() }) {
            val customName = stand.customName!!
            if (!customName.string.contains("Lv")) continue
            val text = visibleText(customName)
            if (!text.startsWith("[Lv")) continue
            val m = nameTag.matchEntire(text) ?: continue
            val (name, color, corrupted) = creature(m.groups["name"]!!.value) ?: continue
            val hp = m.groups["hp"]!!.value
            val shuriken = SHURIKEN in m.groups["after"]!!.value
            list += Tagged(name, color, hp, parseShort(hp.substringBefore('/')), parseShort(hp.substringAfter('/')), stand, corrupted, shuriken)
        }
        tagged = list
        hidden = if (!config.hidePlayers) emptySet() else {
            val rare = list.filter { it.name in SeaCreatures.RARE }
            if (rare.isEmpty()) emptySet() else level.players().filter { p ->
                p !== player && rare.any { t -> p.distanceToSqr(t.stand) <= 100.0 }
            }.map { it.id }.toSet()
        }
    }

    /** MixinEntityRenderDispatcher: other players near a chosen sea creature aren't rendered. */
    @JvmStatic
    fun shouldHidePlayer(entity: Entity): Boolean = entity is Player && entity.id in hidden

    override fun onWorldChange() {
        doubleHook = false
        tagged = emptyList()
        hidden = emptySet()
    }

    // ---------------- HUD ----------------

    override fun isEnabled() = config.hpHud

    override fun shownInEditor() = isEnabled() && onFishingIsland()

    /** Islands with sea creatures (water / lava fishing): the HP HUD is only there. */
    private val fishingIslands = setOf(
        "Private Island", "Hub", "The Park", "Spider's Den", "The Farming Islands", "Jerry's Workshop", "Crimson Isle",
        "Crystal Hollows", "Backwater Bayou", "Lotus Atoll", "Moonglade Marsh", "Galatea",
    )

    private fun onFishingIsland() = SkyBlockData.stableIsland in fishingIslands

    override fun lines(): List<HudLine> {
        if (!isEnabled() || !onFishingIsland()) return emptyList()
        val player = mc.player ?: return emptyList()
        val shown = tagged.filter { selected(config.hpList, it.name) && it.stand.isAlive && player.distanceToSqr(it.stand) <= 900.0 }
            .sortedBy { it.current }.take(8)
        return shown.map {
            val name = if (it.corrupted) "§5§ka§r ${it.color}§l${it.name}§r §5§ka§r" else "${it.color}§l${it.name}§r"
            val shuriken = if (it.shuriken) " §b$SHURIKEN" else ""
            HudLine("$name ${hpColor(it.current, it.max)}${it.hp.substringBefore('/')}§f/§a${it.hp.substringAfter('/')}§c❤$shuriken")
        }
    }

    /** Current HP color like SkyBlock name tags: green above half, yellow above a quarter, red below. */
    private fun hpColor(current: Double, max: Double): String {
        if (max <= 0) return "§a"
        val ratio = current / max
        return when {
            ratio > 0.5 -> "§a"
            ratio > 0.25 -> "§e"
            else -> "§c"
        }
    }

    override fun previewLines() = listOf(
        HudLine("§c§lJawbus Follower §e1.2M§f/§a3M§c❤"),
        HudLine("§d§lLord Jawbus §a69M§f/§a100M§c❤"),
    )

    /** For the share buttons: a clickable chat line. */
    fun clickable(text: String, command: String, hover: String): Component =
        Component.literal(text).withStyle {
            it.withClickEvent(net.minecraft.network.chat.ClickEvent.RunCommand(command))
                .withHoverEvent(net.minecraft.network.chat.HoverEvent.ShowText(Component.literal(hover)))
        }
}
