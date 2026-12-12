package dev.ice.gui

import com.mojang.authlib.GameProfile
import dev.ice.Ice.mc
import dev.ice.features.pv.PvApi
import dev.ice.features.pv.PvItem
import dev.ice.features.pv.PvParser
import dev.ice.features.pv.PvProfile
import dev.ice.utils.ItemIcons
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.InventoryScreen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.player.AbstractClientPlayer
import net.minecraft.client.player.RemotePlayer
import net.minecraft.core.component.DataComponents
import net.minecraft.network.chat.Component
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.player.PlayerSkin
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import java.util.Locale
import java.util.UUID

private val pvLog = org.slf4j.LoggerFactory.getLogger("ICE PV")

/**
 * Profile viewer in the HateCheaters style: dark rounded window, six big buttons on the left filling its height
 * (Overview, Profile, Dungeons, Inventory, Pets, the player's name), rounded cards on the right.
 * Overview: name card + profile card on top, stats card, player model card.
 * Inventory: Basic (armor + equipment, inventory, hotbar), Wardrobe, Talismans, Backpacks, Ender Chest, big slots.
 */
class PvScreen(private val target: String, private val profileName: String? = null) : Screen(Component.literal("ICE PV")) {
    private enum class Tab(val label: String) { OVERVIEW("Overview"), PROFILE("Profile"), DUNGEONS("Dungeons"), INVENTORY("Inventory"), PETS("Pets") }
    private enum class InvTab(val label: String) { BASIC("Basic"), EQUIPMENT("Equipment"), WARDROBE("Wardrobe"), TALISMANS("Talismans"), BACKPACKS("Backpacks"), ENDER("Ender Chest") }

    private var tab = Tab.OVERVIEW
    /** Profile card on Overview: the list of the player's profiles is open. */
    private var profilesOpen = false
    private var invTab = InvTab.BASIC
    private var page = 0
    private var backpack = 0
    @Volatile private var profile: PvProfile? = null
    @Volatile private var error: String? = null
    private var model: RemotePlayer? = null
    private val stacks = HashMap<PvItem, ItemStack>()
    private val petItems = HashMap<PvProfile.Pet, PvItem>()

    private class Hit(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val action: () -> Unit)
    private val hits = ArrayList<Hit>()

    companion object {
        private const val BG = 0xF21B1B1B.toInt()
        private const val BUTTON = 0xFF242424.toInt()
        private const val BUTTON_HOVER = 0xFF2E2E2E.toInt()
        private const val TEAL = 0xFF00ADAD.toInt()
        private const val CARD = 0xFF222222.toInt()
        private const val SLOT = 0xFF262626.toInt()

        /** Skins of the viewer's player models (from MixinAbstractClientPlayer). */
        private val skins = java.util.concurrent.ConcurrentHashMap<UUID, PlayerSkin>()

        @JvmStatic
        fun skinFor(player: AbstractClientPlayer): PlayerSkin? = skins[player.uuid]
    }

    init {
        PvApi.profile(target, profileName).whenComplete { p, e ->
            if (p != null) mc.execute { loaded(p) } else error = (e?.cause ?: e)?.message ?: "Unknown error"
        }
    }

    private fun loaded(p: PvProfile) {
        profile = p
        // Every icon of every tab starts downloading now, in parallel (not one by one as the tabs are opened)
        val all = p.inventory + p.armor + p.equipment + p.enderChest + p.accessories + p.wardrobe + p.equipmentWardrobe +
            p.backpacks.flatMap { b -> b?.let { listOf(it.first) + it.second } ?: emptyList() }
        dev.ice.data.NeuItems.prefetch(all.mapNotNull { it?.id } + p.pets.flatMap { listOf(petId(it), basePetId(it)) })
        // Head skins start loading now too, for every tab (not when a tab is opened: no Steve heads popping in)
        for (item in all) if (item != null) dev.ice.render.BigItems.preload(stackOf(item))
        // The player model is optional: if it can't be made, the page works without it
        runCatching { makeModel(p) }.onFailure { model = null; pvLog.warn("[ICE PV] player model failed", it) }
    }

    private fun makeModel(p: PvProfile) {
        val level = mc.level ?: return
        val uuid = runCatching { UUID.fromString(p.uuid.replaceFirst(Regex("(\\w{8})(\\w{4})(\\w{4})(\\w{4})(\\w{12})"), "$1-$2-$3-$4-$5")) }.getOrNull() ?: return
        val player = RemotePlayer(level, GameProfile(uuid, p.name))
        // Not in the world, but other mods (e.g. glow features) read the entity id while rendering: give it one
        player.setId(-424242 - (System.nanoTime() and 0xFFFF).toInt())
        val slots = listOf(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)
        p.armor.forEachIndexed { i, item -> if (item != null && i < 4) player.setItemSlot(slots[i], stackOf(item)) }
        // In the hand: the first weapon-like item of the hotbar
        p.inventory.take(9).firstOrNull { it != null }?.let { player.setItemSlot(EquipmentSlot.MAINHAND, stackOf(it)) }
        model = player
        Thread({
            runCatching {
                val full = mc.services().sessionService().fetchProfile(uuid, false)?.profile() ?: return@runCatching
                mc.skinManager.get(full).thenAccept { opt -> opt.ifPresent { skins[uuid] = it } }
            }
        }, "ICE PV skin").apply { isDaemon = true }.start()
    }

    override fun removed() {
        model?.let { skins.remove(it.uuid) }
        super.removed()
    }

    /**
     * The icon: ICE's NEU icon (old textures first, like everywhere in ICE) + leather dye and glint from the item's NBT.
     * Only a real NEU icon is kept; until it's loaded (or when NEU doesn't know the item) the item's own vanilla look
     * from its NBT is shown (glass panes, heads with their skin), else a look-alike.
     * Pets: NEU's icon of that tier, else of the nearest tier NEU has.
     */
    private fun stackOf(item: PvItem): ItemStack {
        stacks[item]?.let { return it }
        // Skins: the item's own head texture is the skinned one. Dyes: the item's own leather piece carries the dye
        // when NEU's icon can't be dyed.
        if (item.skinned && item.skull != null) vanillaStack(item)?.let { v -> return decorate(v, item).also { stacks[item] = it } }
        val neu = (neuIcon(item.id) ?: item.altId?.let { neuIcon(it) })?.let { n ->
            if (item.color != null && !n.`is`(net.minecraft.tags.ItemTags.CAULDRON_CAN_REMOVE_DYE)) vanillaStack(item)?.takeIf { it.`is`(net.minecraft.tags.ItemTags.CAULDRON_CAN_REMOVE_DYE) } ?: n
            else n
        }
        if (neu == null) {
            return fallbacks.getOrPut(item) {
                decorate((vanillaStack(item) ?: ItemIcons.forItem(item.name.replace(Regex("§."), ""))).copy(), item)
            }
        }
        return decorate(neu.copy(), item).also { stacks[item] = it; fallbacks.remove(item); dev.ice.render.BigItems.preload(it) }
    }

    /** NEU id of a pet's icon: its skin when it has one ("PET_SKIN_PHOENIX_ICE"), else "TYPE;tier". */
    private fun petId(pet: PvProfile.Pet) = pet.skin?.let { "PET_SKIN_$it" } ?: basePetId(pet)
    private fun basePetId(pet: PvProfile.Pet) = "${pet.type};${PvParser.tierIndex(pet.tier)}"

    private fun neuIcon(id: String): ItemStack? {
        if (id.isBlank()) return null
        dev.ice.data.NeuItems.icon(id)?.let { return it }
        // Pets "TYPE;tier": the same pet in another tier (NEU lists Phoenix only as SPECIAL, ...)
        val type = id.substringBefore(';', "").takeIf { it.isNotEmpty() && id.substringAfter(';').toIntOrNull() != null } ?: return null
        val tier = id.substringAfter(';').toInt()
        return (0..8).sortedBy { kotlin.math.abs(it - tier) }.firstNotNullOfOrNull { t -> dev.ice.data.NeuItems.icon("$type;$t") }
    }

    /** The vanilla item from the 1.8 NBT: numeric id + damage -> today's item (game's own data fixer tables), head skin. */
    private fun vanillaStack(item: PvItem): ItemStack? = runCatching {
        if (item.legacyId <= 0 && item.skull == null) return null
        val old = if (item.legacyId > 0) net.minecraft.util.datafix.fixes.ItemIdFix.getItem(item.legacyId) else "minecraft:skull"
        val name = net.minecraft.util.datafix.fixes.ItemStackTheFlatteningFix.updateItem(old, item.damage) ?: old
        val id = if (item.skull != null) "minecraft:player_head" else name
        val type = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.parse(id))
        if (type == net.minecraft.world.item.Items.AIR) return null
        val stack = ItemStack(type)
        item.skull?.let { skin ->
            val properties = com.mojang.authlib.properties.PropertyMap(
                com.google.common.collect.ImmutableMultimap.of("textures", com.mojang.authlib.properties.Property("textures", skin)),
            )
            val profile = GameProfile(UUID.nameUUIDFromBytes(skin.toByteArray()), "ICE", properties)
            stack.set(DataComponents.PROFILE, net.minecraft.world.item.component.ResolvableProfile.createResolved(profile))
        }
        stack
    }.getOrNull()

    private val fallbacks = HashMap<PvItem, ItemStack>()

    private fun decorate(s: ItemStack, item: PvItem): ItemStack {
        s.count = item.count.coerceIn(1, 99)
        item.color?.let { c -> runCatching { s.set(DataComponents.DYED_COLOR, DyedItemColor(c)) } }
        if (item.glint) s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true)
        return s
    }

    // ---------------- layout ----------------

    private var x1 = 0; private var y1 = 0; private var x2 = 0; private var y2 = 0
    private val pad = 6
    private val sideW = 96
    private val contentX get() = x1 + pad + sideW + pad
    private val contentRight get() = x2 - pad
    private val contentTop get() = y1 + pad
    private val contentBottom get() = y2 - pad

    private fun layout() {
        val vw = (width / ui).toInt()
        val vh = (height / ui).toInt()
        val w = (vw - 30).coerceAtMost(470)
        val h = (vh - 30).coerceAtMost(270)
        x1 = (vw - w) / 2
        y1 = (vh - h) / 2
        x2 = x1 + w
        y2 = y1 + h
    }

    private fun inside(mx: Int, my: Int, a: Int, b: Int, c: Int, d: Int) = mx in a until c && my in b until d

    private fun scaledText(g: GuiGraphicsExtractor, text: String, x: Float, y: Float, scale: Float, color: Int = -1, shadow: Boolean = false) {
        val pose = g.pose()
        pose.pushMatrix()
        pose.translate(x, y)
        pose.scale(snap(scale))
        g.text(font, text, 0, 0, color, shadow)
        pose.popMatrix()
    }

    private fun centered(g: GuiGraphicsExtractor, text: String, cx: Int, cy: Int, scale: Float) {
        val k = snap(scale)
        scaledText(g, text, cx - font.width(text) * k / 2f, cy - 4 * k, k)
    }

    private fun button(g: GuiGraphicsExtractor, text: String, a: Int, b: Int, c: Int, d: Int, mx: Int, my: Int, selected: Boolean, scale: Float = 1.25f, fit: Int = 8, action: () -> Unit) {
        val hover = inside(mx, my, a, b, c, d)
        val t = Anim.value("pv/btn/$text/$a", if (hover && !selected) 1f else 0f, 120f)
        val color = if (selected) TEAL else Anim.blend(BUTTON, BUTTON_HOVER, t)
        round(g, a, b, c, d, color, 5)
        val s = scale.coerceAtMost((c - a - fit).toFloat() / font.width(text).coerceAtLeast(1))
        centered(g, text, (a + c) / 2, (b + d) / 2, s)
        hits += Hit(a, b, c, d, action)
    }

    private fun card(g: GuiGraphicsExtractor, a: Int, b: Int, c: Int, d: Int) = round(g, a, b, c, d, CARD, 5)

    /** Smooth (anti-aliased) rounded rectangle. */
    private fun round(g: GuiGraphicsExtractor, a: Int, b: Int, c: Int, d: Int, color: Int, r: Int) = SmoothTextures.round(g, a, b, c, d, color, r)

    /**
     * The window is drawn a bit smaller than the GUI scale (GUI scale 4 -> 82.5 %); text sizes are snapped to whole
     * screen pixels (snap), so letters stay even. Mouse positions are divided by it.
     */
    private var ui = 1f
    private fun uiScale(): Float {
        val gs = mc.window.guiScale
        return if (gs >= 3) ((gs - 1f) / gs * 1.1f).coerceAtMost(1f) else 1f
    }

    /** Text scale snapped so a font pixel is a whole number of screen pixels (no uneven, blurry looking letters). */
    private fun snap(scale: Float): Float {
        val px = mc.window.guiScale * ui
        val wanted = scale * px
        // At least 2 screen pixels per font pixel when the wanted size is close to it: 1 px letters can't be read
        val whole = if (wanted in 1.6f..2f) 2f else kotlin.math.floor(wanted)
        return if (whole >= 1f) whole / px else scale
    }

    /** Tooltips are drawn after the window, without its scale. */
    private fun tooltip(g: GuiGraphicsExtractor, lines: List<String>, mx: Int, my: Int) =
        g.setComponentTooltipForNextFrame(font, lines.map { Component.literal(it) }, (mx * ui).toInt(), (my * ui).toInt())

    override fun extractRenderState(g: GuiGraphicsExtractor, realX: Int, realY: Int, delta: Float) {
        super.extractRenderState(g, realX, realY, delta)
        hits.clear()
        ui = uiScale()
        val pose = g.pose()
        pose.pushMatrix()
        pose.scale(ui)
        try {
            draw(g, (realX / ui).toInt(), (realY / ui).toInt())
        } finally {
            pose.popMatrix()
        }
    }

    private fun draw(g: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        layout()
        round(g, x1, y1, x2, y2, BG, 7)

        // Six buttons filling the height: the tabs, then the player's name (click: next profile)
        val gap = 5
        val bh = (y2 - y1 - 2 * pad - 5 * gap) / 6
        var by = y1 + pad
        for (t in Tab.entries) {
            button(g, t.label, x1 + pad, by, x1 + pad + sideW, by + bh, mouseX, mouseY, t == tab) { tab = t; page = 0 }
            by += bh + gap
        }
        val p = profile
        // The player's name (profiles are switched with the profile card on Overview)
        round(g, x1 + pad, by, x1 + pad + sideW, by + bh, BUTTON, 5)
        val nameText = p?.name ?: "???"
        centered(g, nameText, x1 + pad + sideW / 2, by + bh / 2, 1.4f.coerceAtMost((sideW - 8).toFloat() / font.width(nameText).coerceAtLeast(1)))

        val cx = (contentX + contentRight) / 2
        val cy = (y1 + y2) / 2
        when {
            p == null && error != null -> {
                centered(g, "Failed to grab profile data.", cx, cy - 6, 1.8f)
                val e = "§7$error"
                g.text(font, e, cx - font.width(e) / 2, cy + 14, -1, false)
            }
            p == null -> centered(g, "Loading" + ".".repeat(((System.currentTimeMillis() / 400) % 4).toInt()), cx, cy, 3f)
            else -> when (tab) {
                Tab.OVERVIEW -> overview(g, p, mouseX, mouseY)
                Tab.PROFILE -> profileTab(g, p)
                Tab.DUNGEONS -> dungeons(g, p)
                Tab.INVENTORY -> inventory(g, p, mouseX, mouseY)
                Tab.PETS -> pets(g, p, mouseX, mouseY)
            }
        }
    }

    // ---------------- formatting ----------------

    private fun coins(v: Double): String = when {
        v >= 1e9 -> String.format(Locale.ROOT, "%.2fB", v / 1e9)
        v >= 1e6 -> String.format(Locale.ROOT, "%.2fM", v / 1e6)
        v >= 1e3 -> String.format(Locale.ROOT, "%.1fk", v / 1e3)
        else -> String.format(Locale.ROOT, "%.0f", v)
    }

    private fun num(v: Long) = String.format(Locale.ROOT, "%,d", v)
    private fun f2(v: Double) = String.format(Locale.ROOT, "%.2f", v)
    private fun pretty(id: String) = id.lowercase().split('_').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    private val rarityColor = mapOf(
        "COMMON" to "§f", "UNCOMMON" to "§a", "RARE" to "§9", "EPIC" to "§5", "LEGENDARY" to "§6", "MYTHIC" to "§d",
        "DIVINE" to "§b", "SPECIAL" to "§c", "VERY_SPECIAL" to "§c",
    )

    /** HateCheaters' value colors: share of [max] -> white, green, blue, purple, gold, pink, red, aqua (= max). */
    private fun colorCode(v: Double, max: Double): String = when {
        v >= max -> "§b"
        v >= max * 0.9 -> "§c"
        v >= max * 0.75 -> "§d"
        v >= max * 0.65 -> "§6"
        v >= max * 0.5 -> "§5"
        v >= max * 0.25 -> "§9"
        v >= max * 0.1 -> "§a"
        else -> "§f"
    }

    private fun colorize(v: Double, max: Double, text: String = f2(v)) = colorCode(v, max) + text

    /** HateCheaters' text box: optional big centered title, lines spread evenly over the height. */
    private fun textBox(g: GuiGraphicsExtractor, a: Int, b: Int, c: Int, d: Int, title: String?, titleScale: Float, lines: List<String>, scale: Float) {
        val count = lines.size + if (title != null) 1 else 0
        if (count == 0) return
        val entry = (d - b).toFloat() / count
        title?.let {
            val s = titleScale.coerceAtMost((c - a - 4).toFloat() / font.width(it).coerceAtLeast(1)).coerceAtMost(entry / 10f).let(::snap)
            scaledText(g, it, (a + c) / 2f - font.width(it) * s / 2f, b + entry / 2f - 4 * s, s)
        }
        lines.forEachIndexed { i, line ->
            val cy = b + entry * (i + if (title != null) 1 else 0) + entry / 2f
            val s = scale.coerceAtMost((c - a - 4).toFloat() / font.width(line).coerceAtLeast(1)).coerceAtMost(entry / 10f).let(::snap)
            scaledText(g, line, a.toFloat(), cy - 4 * s, s)
        }
    }

    private val skillColor = mapOf(
        "mining" to "7", "foraging" to "2", "enchanting" to "5", "carpentry" to "e", "farming" to "6", "combat" to "c",
        "fishing" to "b", "alchemy" to "d", "runecrafting" to "3", "social" to "a",
    )
    private val slayerColor = mapOf("zombie" to "a", "enderman" to "5", "vampire" to "c", "blaze" to "6", "spider" to "8")
    private val classColor = mapOf("Berserk" to "§c", "Archer" to "§6", "Healer" to "§d", "Mage" to "§b", "Tank" to "§7")

    // ---------------- Overview ----------------

    private fun overview(g: GuiGraphicsExtractor, p: PvProfile, mx: Int, my: Int) {
        val modelW = ((contentRight - contentX) * 0.36f).toInt()
        val midRight = contentRight - modelW - pad
        val topH = 26
        // Name card and profile card
        card(g, contentX, contentTop, midRight, contentTop + topH)
        centered(g, p.name, (contentX + midRight) / 2, contentTop + topH / 2, 1.5f)
        val pl = midRight + pad
        val profHover = inside(mx, my, pl, contentTop, contentRight, contentTop + topH)
        round(g, pl, contentTop, contentRight, contentTop + topH, if (profHover || profilesOpen) BUTTON_HOVER else CARD, 5)
        val mode = when (p.gameMode) { "ironman" -> "ironman"; "island" -> "stranded"; "bingo" -> "bingo"; else -> "normal" }
        val arrow = if (p.otherProfiles.size > 1) (if (profilesOpen) " §7▲" else " §7▼") else ""
        centered(g, "§a${p.profileName} §7($mode)$arrow", (pl + contentRight) / 2, contentTop + topH / 2, 1.25f)
        hits += Hit(pl, contentTop, contentRight, contentTop + topH) { profilesOpen = !profilesOpen && p.otherProfiles.size > 1 }

        // Stats card
        val top = contentTop + topH + pad
        card(g, contentX, top, midRight, contentBottom)
        val pet = p.pets.firstOrNull { it.active }
        val lines = listOf(
            "Level§7: ${colorize(Math.floor(p.sbLevel), 500.0, p.sbLevel.toInt().toString())}",
            "§4Cata Level§7: ${colorize(p.dungeons.catacombs.level, 50.0)}",
            "§6Skill Average§7: ${colorize(p.cappedSkillAverage, 55.0)}",
            "§bSecrets§7: ${colorize(p.dungeons.secrets.toDouble(), 100000.0, num(p.dungeons.secrets))} §7(${colorize(p.dungeons.secretsPerRun, 15.0)}§7)",
            "Magical Power§7: ${colorize(p.magicalPower.toDouble(), 2000.0, p.magicalPower.toString())}",
            if (pet != null) "${rarityColor[pet.tier] ?: "§f"}${pretty(pet.type)}${pet.heldItem?.let { " §7(§f${pretty(it.removePrefix("PET_ITEM_"))}§7)" } ?: ""}" else "§fNone!",
        )
        textBox(g, contentX + 8, top + 6, midRight - 8, contentBottom - 6, null, 0f, lines, 1.25f)

        // Model card
        card(g, midRight + pad, top, contentRight, contentBottom)
        model?.let { m ->
            runCatching {
                fun r(v: Int) = (v * ui).toInt()
                InventoryScreen.extractEntityInInventoryFollowsMouse(
                    g, r(midRight + pad), r(top + 4), r(contentRight), r(contentBottom - 4), r(((contentBottom - top) * 0.38f).toInt()),
                    0.0625f, mx * ui, my * ui, m,
                )
            }.onFailure { model = null; pvLog.warn("[ICE PV] player model render failed", it) }
        }

        // Profiles list under the profile card (drawn last: over the model)
        if (profilesOpen) {
            val rowH = 18
            var ry = contentTop + topH + 2
            for (name in p.otherProfiles) {
                val hover = inside(mx, my, pl, ry, contentRight, ry + rowH)
                val current = name.equals(p.profileName, true)
                round(g, pl, ry, contentRight, ry + rowH, if (current) TEAL else if (hover) BUTTON_HOVER else BUTTON, 4)
                centered(g, (if (current) "§f" else "§a") + name, (pl + contentRight) / 2, ry + rowH / 2, 1.1f)
                if (!current) hits += Hit(pl, ry, contentRight, ry + rowH) { mc.gui.setScreen(PvScreen(p.name, name)) }
                ry += rowH + 2
            }
        }
    }

    // ---------------- Profile (HateCheaters: skills | slayers / money) ----------------

    private fun truncate(v: Double) = coins(v)

    private fun profileTab(g: GuiGraphicsExtractor, p: PvProfile) {
        val half = (contentRight - contentX - pad) / 2
        val leftR = contentX + half
        val rightL = leftR + pad
        val midY = (contentTop + contentBottom) / 2
        card(g, contentX, contentTop, leftR, contentBottom)
        card(g, rightL, contentTop, contentRight, midY - pad / 2)
        card(g, rightL, midY + pad / 2, contentRight, contentBottom)

        val skills = p.skills.filter { it.xp > 0 }.sortedByDescending { it.xp }.map { s ->
            val c = skillColor[s.key] ?: "f"
            "§$c${s.name}§7: ${colorize(s.raw.coerceAtMost(s.cap.toDouble()), s.cap.toDouble())} §7(${f2(s.raw)})"
        }
        textBox(
            g, contentX + 7, contentTop + 4, leftR - 7, contentBottom - 4,
            "§6Skill Average§7: ${colorize(p.cappedSkillAverage, 55.0)}", 1.35f, skills, 1.1f,
        )

        val slayers = p.slayers.sortedByDescending { it.xp }.map { s ->
            val c = slayerColor[s.key] ?: "f"
            "§$c${s.name}§7: ${colorize(s.progressLevel, s.cap.toDouble())} §7(${truncate(s.xp.toDouble())})"
        }
        textBox(g, rightL + 7, contentTop + 4, contentRight - 7, midY - pad / 2 - 4, null, 0f, slayers, 1.1f)

        val gold = p.goldCollection
        val money = listOf(
            "§6Purse§7: §f${truncate(p.purse)}",
            "§6Bank§7: §f${p.coopBank?.let { truncate(it) } ?: "0"}" + (p.personalBank?.let { " §7| §f${truncate(it)}" } ?: ""),
            "§6Gold Collection§7: ${colorize(gold.toDouble(), 100_000_000.0, num(gold))} §8(${gold.toString().length})",
        )
        textBox(g, rightL + 7, midY + pad / 2 + 4, contentRight - 7, contentBottom - 4, null, 0f, money, 1.1f)
    }

    // ---------------- Dungeons ----------------

    private fun time(ms: Long?): String {
        if (ms == null || ms <= 0) return "§cDNF"
        val s = ms / 1000
        return String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
    }

    private fun dungeons(g: GuiGraphicsExtractor, p: PvProfile) {
        val d = p.dungeons
        val half = (contentRight - contentX - pad) / 2
        val leftR = contentX + half
        val rightL = leftR + pad
        val midY = (contentTop + contentBottom) / 2
        val top1 = contentTop
        val bot1 = midY - pad / 2
        val top2 = midY + pad / 2
        card(g, contentX, top1, leftR, bot1)
        card(g, rightL, top1, contentRight, bot1)
        card(g, contentX, top2, leftR, contentBottom)
        card(g, rightL, top2, contentRight, contentBottom)

        // Catacombs + secrets
        textBox(
            g, contentX + 7, top1 + 4, leftR - 7, bot1 - 4,
            "§4Cata Level§7: ${colorize(d.catacombs.level, 50.0)}", 1.7f,
            listOf(
                "§bSecrets§7: ${colorize(d.secrets.toDouble(), 100000.0, num(d.secrets))}",
                "§dAverage Secret Count§7: ${colorize(d.secretsPerRun, 15.0)}",
                "§cBlood Mob Kills§7: §f${num(d.bloodMobKills)}",
                "§7Spirit Pet: ${if (d.spiritPet) "§2§lFound!" else "§4§lMissing!"}",
            ),
            1.05f,
        )
        // Classes
        val selected = d.classes.firstOrNull { it.selected }?.name
        textBox(
            g, contentX + 7, top2 + 4, leftR - 7, contentBottom - 4,
            "§6Class Average§7: ${colorize(d.classAverage, 50.0)}", 1.5f,
            listOf("§aSelected Class§7: ${selected?.let { (classColor[it] ?: "§f") + it } ?: "§8-"}") +
                d.classes.map { "${classColor[it.name] ?: "§f"}${it.name}§7: ${colorize(it.level.level, 50.0)}" },
            1.05f,
        )
        // Floors: completions | fastest | S | S+
        fun stats(f: PvProfile.Floor) = "§f${if (f.completions > 0) num(f.completions.toLong()) else "§cDNF"} §7| §f${time(f.fastest)} §7| §f${time(f.fastestS)} §7| §a${time(f.fastestSPlus)}"
        textBox(g, rightL + 7, top1 + 4, contentRight - 7, bot1 - 4, null, 0f,
            d.floors.map { "§3${if (it.name == "Entrance") "Entrance" else "Floor " + it.name.removePrefix("F")}: ${stats(it)}" }, 1.0f)
        textBox(g, rightL + 7, top2 + 4, contentRight - 7, contentBottom - 4, null, 0f,
            d.masterFloors.map { "§cMM ${it.name.removePrefix("M")}: ${stats(it)}" }, 1.0f)
    }

    // ---------------- Inventory ----------------

    private fun slot(g: GuiGraphicsExtractor, item: PvItem?, x: Int, y: Int, size: Int, mx: Int, my: Int) {
        round(g, x, y, x + size, y + size, SLOT, 4)
        item ?: return
        val scale = (size - 4) / 16f
        val pose = g.pose()
        val stack = stackOf(item)
        val drawn = dev.ice.render.BigItems.draw(g, stack, x + 2, y + 2, size - 4)
        pose.pushMatrix()
        pose.translate(x + (size - 16 * scale) / 2f, y + (size - 16 * scale) / 2f)
        pose.scale(scale)
        if (!drawn) g.item(stack, 0, 0)
        if (item.count > 1) {
            val c = item.count.toString()
            g.text(font, c, 17 - font.width(c), 9, -1, true)
        }
        pose.popMatrix()
        if (inside(mx, my, x, y, x + size, y + size)) {
            tooltip(g, listOf(item.name) + item.lore, mx, my)
        }
    }

    /** 9 columns filling the width; returns the slot size. */
    private fun slotSize(rows: Int, top: Int, bottom: Int = contentBottom, extra: Int = 0): Int {
        val gap = 4
        val byWidth = (contentRight - contentX - 8 * gap) / 9
        val byHeight = (bottom - top - extra - (rows - 1) * gap) / rows
        return minOf(byWidth, byHeight).coerceAtLeast(16)
    }

    private fun grid(g: GuiGraphicsExtractor, items: List<PvItem?>, top: Int, rows: Int, mx: Int, my: Int, size: Int) {
        val gap = 4
        val left = contentX + (contentRight - contentX - (9 * size + 8 * gap)) / 2
        for (i in 0 until rows * 9) {
            slot(g, items.getOrNull(i), left + (i % 9) * (size + gap), top + (i / 9) * (size + gap), size, mx, my)
        }
    }

    /** Top of a block of [rows] rows (+ [extra] px) of [size], centered in [top]..[bottom]. */
    private fun centeredTop(top: Int, bottom: Int, rows: Int, size: Int, extra: Int = 0): Int =
        top + ((bottom - top) - (rows * size + (rows - 1) * 4 + extra)).coerceAtLeast(0) / 2

    private fun pager(g: GuiGraphicsExtractor, pages: Int, mx: Int, my: Int) {
        if (pages <= 1) return
        val y = contentBottom - 14
        val cx = (contentX + contentRight) / 2
        button(g, "◀", cx - 50, y, cx - 30, y + 14, mx, my, false, 1f) { page = (page - 1).coerceAtLeast(0) }
        val t = "§7${page + 1} / $pages"
        g.text(font, t, cx - font.width(t) / 2, y + 3, -1, false)
        button(g, "▶", cx + 30, y, cx + 50, y + 14, mx, my, false, 1f) { page = (page + 1).coerceAtMost(pages - 1) }
    }

    private fun inventory(g: GuiGraphicsExtractor, p: PvProfile, mx: Int, my: Int) {
        // Sub tabs filling the width
        val tabs = InvTab.entries
        val tabGap = 3
        val tw = (contentRight - contentX - (tabs.size - 1) * tabGap) / tabs.size
        // One text size for all the sub tabs (the one the longest label fits with), not a tiny "Ender Chest" next to a big "Basic"
        val tabScale = snap(tabs.minOf { (tw - 6).toFloat() / font.width(it.label) }.coerceAtMost(1f))
        tabs.forEachIndexed { i, t ->
            val tx = contentX + i * (tw + tabGap)
            button(g, t.label, tx, contentTop, tx + tw, contentTop + 24, mx, my, t == invTab, tabScale, fit = 6) { invTab = t; page = 0; backpack = 0 }
        }
        val area = contentTop + 24 + pad
        val apiOff = { g.text(font, "§8Inventory API is off", contentX + 4, area + 4, -1, false) }
        /** Pages of 36 / 45 with the pager at the bottom: the grid is centered above it. */
        fun paged(list: List<PvItem?>, perPage: Int) {
            val rows = perPage / 9
            val pages = ((list.size + perPage - 1) / perPage).coerceAtLeast(1)
            page = page.coerceIn(0, pages - 1)
            val bottom = if (pages > 1) contentBottom - 18 else contentBottom
            val size = slotSize(rows, area, bottom)
            grid(g, list.drop(page * perPage).take(perPage), centeredTop(area, bottom, rows, size), rows, mx, my, size)
            pager(g, pages, mx, my)
        }
        when (invTab) {
            InvTab.BASIC -> {
                if (p.inventory.isEmpty()) return apiOff()
                // Armor + equipment (8 together), the inventory, the hotbar; a little space between the parts
                val split = 6
                val size = slotSize(5, area, extra = 2 * split)
                var y = centeredTop(area, contentBottom, 5, size, 2 * split)
                // Armor on the left, equipment on the right, an empty space (no slot) of one slot between them
                val gap = 4
                val left = contentX + (contentRight - contentX - (9 * size + 8 * gap)) / 2
                for (i in 0 until 4) {
                    slot(g, p.armor.getOrNull(i), left + i * (size + gap), y, size, mx, my)
                    slot(g, p.equipment.getOrNull(i), left + (5 + i) * (size + gap), y, size, mx, my)
                }
                y += size + 4 + split
                grid(g, p.inventory.drop(9).take(27), y, 3, mx, my, size)
                y += 3 * (size + 4) + split
                grid(g, p.inventory.take(9), y, 1, mx, my, size)
            }
            InvTab.EQUIPMENT -> {
                if (p.equipmentWardrobe.isEmpty()) return apiOff()
                paged(p.equipmentWardrobe, 36)
            }
            InvTab.WARDROBE -> {
                if (p.wardrobe.isEmpty()) return apiOff()
                paged(p.wardrobe, 36)
            }
            InvTab.TALISMANS -> {
                if (p.accessories.isEmpty()) return apiOff()
                paged(p.accessories.filterNotNull(), 36)
            }
            InvTab.BACKPACKS -> {
                if (p.backpacks.isEmpty()) return apiOff()
                // Rows 1-2: the 18 backpack slots (click = open), then the open one's contents (up to 5 rows)
                val split = 6
                val size = slotSize(7, area, extra = split)
                val gap = 4
                val left = contentX + (contentRight - contentX - (9 * size + 8 * gap)) / 2
                if (p.backpacks.getOrNull(backpack) == null) backpack = p.backpacks.indexOfFirst { it != null }.coerceAtLeast(0)
                val contents = p.backpacks.getOrNull(backpack)?.second ?: emptyList()
                val contentRows = ((contents.size + 8) / 9).coerceIn(1, 5)
                val top = centeredTop(area, contentBottom, 7, size, split)
                for (i in 0 until 18) {
                    val bx = left + (i % 9) * (size + gap)
                    val by = top + (i / 9) * (size + gap)
                    val bp = p.backpacks.getOrNull(i)
                    if (i == backpack && bp != null) round(g, bx - 1, by - 1, bx + size + 1, by + size + 1, TEAL, 5)
                    slot(g, bp?.first, bx, by, size, mx, my)
                    if (bp != null) hits += Hit(bx, by, bx + size, by + size) { backpack = i }
                }
                grid(g, contents, top + 2 * (size + gap) + split, contentRows, mx, my, size)
            }
            InvTab.ENDER -> {
                if (p.enderChest.isEmpty()) return apiOff()
                paged(p.enderChest, 45)
            }
        }
    }

    // ---------------- Pets ----------------

    private fun pets(g: GuiGraphicsExtractor, p: PvProfile, mx: Int, my: Int) {
        if (p.pets.isEmpty()) return g.text(font, "§8No pets", contentX + 4, contentTop + 4, -1, false)
        val size = slotSize(6, contentTop)
        val gap = 4
        val perPage = 9 * ((contentBottom - contentTop - 18) / (size + gap)).coerceAtLeast(1)
        val pages = (p.pets.size + perPage - 1) / perPage
        page = page.coerceIn(0, pages - 1)
        val left = contentX + (contentRight - contentX - (9 * size + 8 * gap)) / 2
        p.pets.drop(page * perPage).take(perPage).forEachIndexed { i, pet ->
            val px = left + (i % 9) * (size + gap)
            val py = contentTop + (i / 9) * (size + gap)
            if (pet.active) round(g, px - 1, py - 1, px + size + 1, py + size + 1, TEAL, 5)
            val item = petItems.getOrPut(pet) { PvItem(petId(pet), pretty(pet.type), emptyList(), 1, altId = basePetId(pet)) }
            slot(g, item, px, py, size, -1, -1)
            // Level in the pet's rarity color, bold when maxed (100, Golden Dragon 200)
            val lvl = (rarityColor[pet.tier] ?: "§f") + (if (pet.maxed) "§l" else "") + pet.level
            g.text(font, lvl, px + size - 2 - font.width(lvl), py + size - 9, -1, true)
            if (inside(mx, my, px, py, px + size, py + size)) {
                val lines = mutableListOf("§7[Lvl ${pet.level}] ${rarityColor[pet.tier] ?: "§f"}${pretty(pet.type)}")
                if (pet.active) lines += "§a§lACTIVE"
                pet.heldItem?.let { lines += "§7Held: §f${pretty(it.removePrefix("PET_ITEM_"))}" }
                pet.skin?.let { lines += "§7Skin: §d${pretty(it)}" }
                lines += "§7XP: §f${coins(pet.xp)}"
                tooltip(g, lines, mx, my)
            }
        }
        pager(g, pages, mx, my)
    }

    // ---------------- input ----------------

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val mx = (event.x() / ui).toInt()
        val my = (event.y() / ui).toInt()
        for (h in hits.asReversed()) if (mx in h.x1 until h.x2 && my in h.y1 until h.y2) {
            h.action()
            return true
        }
        return super.mouseClicked(event, doubled)
    }

    override fun isPauseScreen() = false
}
