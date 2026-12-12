package dev.ice.gui

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.PriceData
import dev.ice.features.CorpseProfitTracker
import dev.ice.features.DungeonProfitTracker
import dev.ice.features.ExperimentsProfitTracker
import dev.ice.features.KuudraProfitTracker
import dev.ice.features.PestProfitTracker
import dev.ice.features.SlayerProfitTracker
import dev.ice.utils.ItemIcons
import dev.ice.utils.addSeparators
import dev.ice.utils.formatDuration
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component

/**
 * /profit - Profit Trackers menu in the ICE style: tracker tabs on the left (only Pests for now),
 * Session / Total switch, summary cards, drops with icons and rarity colors, pests killed by type, sprays.
 */
class ProfitScreen(private val parent: Screen?, private var tab: String = Config.ui.lastProfitTab.ifEmpty { "Pests" }) : Screen(Component.literal("ICE Profit Trackers")) {

    private val tabs = listOf("Pests", "Experiments", "Dungeons", "Kuudra", "Slayers", "Fishing", "Nucleus", "Corpses")

    // Lowest BIN prices (dyes, pets...) also when /profit is opened outside a slayer quest / dungeon
    init {
        dev.ice.data.AuctionData.tick()
    }

    private class Hitbox(val x1: Int, val y1: Int, val x2: Int, val y2: Int, val onClick: () -> Unit)

    private val hitboxes = mutableListOf<Hitbox>()

    /** Summaries (prices, sorting) are rebuilt 4 times a second, not every frame; a click rebuilds at once. */
    private val summaries = HashMap<String, Pair<Long, Any>>()

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> cached(key: String, build: () -> T): T {
        val now = System.currentTimeMillis()
        summaries[key]?.let { (time, value) -> if (now - time < 250) return value as T }
        return build().also { summaries[key] = now to it }
    }
    /**
     * Summary cards, 3 per row; a row that isn't full stretches its cards over the whole width.
     * Returns the height used (with the gap after).
     */
    private fun drawCards(g: GuiGraphicsExtractor, cards: List<Pair<String, String>>, x: Int, y: Int, w: Int): Int {
        val font = mc.font
        val rows = cards.chunked(3)
        rows.forEachIndexed { r, row ->
            val cardW = (w - 4 * (row.size - 1)) / row.size
            row.forEachIndexed { i, (label, value) ->
                val cx = x + i * (cardW + 4)
                val cy = y + r * 34
                g.fill(cx, cy, cx + cardW, cy + 30, Theme.SECTION)
                g.fill(cx, cy, cx + 2, cy + 30, Theme.ACCENT_DIM)
                g.themed(font, "§7$label", cx + 8, cy + 5, -1, false)
                g.themed(font, value, cx + 8, cy + 17, -1, true)
            }
        }
        return rows.size * 34 + 6
    }

    private var scroll = 0
    private var resetArmedUntil = 0L

    /** Scrollbar track x1, y1, x2, y2, thumb height, max scroll. */
    private var barInfo: IntArray? = null
    private var draggingBar = false
    private var dragOffset = 0

    private fun scrollToMouse(mouseY: Double) {
        val bar = barInfo ?: return
        val trackH = bar[3] - bar[1] - bar[4]
        if (trackH <= 0) return
        val thumbTop = mouseY - bar[1] - dragOffset
        scroll = ((thumbTop / trackH) * bar[5]).toInt().coerceIn(0, bar[5])
    }
    private var contentHeight = 0

    private var panelX = 0
    private var panelY = 0
    private var panelW = 0
    private var panelH = 0
    private val sidebarW = 104
    private val headerH = 22

    private val contentX get() = panelX + sidebarW + 8
    private val contentY get() = panelY + headerH + 30
    private val contentW get() = panelW - sidebarW - 16
    private val contentH get() = panelH - headerH - 36

    private fun layout() {
        panelW = (width - 20).coerceAtMost(480)
        panelH = (height - 20).coerceAtMost(300)
        panelX = (width - panelW) / 2
        panelY = (height - panelH) / 2
    }

    override fun extractBackground(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        // Transparent style: the game behind is blurred (the dimming stays the same in every style)
        if (Theme.blur) runCatching { extractBlurredBackground(context) }
        context.fill(0, 0, width, height, Theme.BACKDROP)
    }

    private val openAnim = Anim.Open()

    override fun extractRenderState(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        super.extractRenderState(context, mouseX, mouseY, delta)
        // Opening: slides up a few pixels and fades in
        openAnim.begin(context)
        try {
            drawWindow(context, mouseX, mouseY)
        } finally {
            openAnim.end(context, panelX, panelY, panelX + panelW, panelY + panelH)
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun drawWindow(context: GuiGraphicsExtractor, mouseX: Int, mouseY: Int) {
        layout()
        hitboxes.clear()
        val font = mc.font

        // Panel and title
        Theme.panel(context, panelX, panelY, panelX + panelW, panelY + panelH)
        Theme.header(context, panelX, panelY, panelX + panelW, panelY + headerH)
        context.themed(font, "§b❄ §f§lICE §3Profit Trackers", panelX + 8, panelY + 7, -1, true)

        // Sidebar with trackers
        context.fill(panelX, panelY + headerH, panelX + sidebarW, panelY + panelH, Theme.SIDEBAR)
        tabs.forEachIndexed { index, name ->
            val y = panelY + headerH + 6 + index * 22
            val selected = name == tab
            val hover = inside(mouseX, mouseY, panelX + 4, y, panelX + sidebarW - 4, y + 18)
            if (selected || hover) context.fill(panelX + 4, y, panelX + sidebarW - 4, y + 18, if (selected) Theme.CONTROL_HOVER else Theme.CONTROL)
            if (selected) context.fill(panelX + 4, y, panelX + 6, y + 18, Theme.ACCENT)
            context.themed(font, name, panelX + 12, y + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            hitboxes += Hitbox(panelX + 4, y, panelX + sidebarW - 4, y + 18) { tab = name; scroll = 0; Config.ui.lastProfitTab = name; Config.save() }
        }

        // Session / Total switch (Experiments: Total only)
        val switchY = panelY + headerH + 6
        val experiments = tab == "Experiments"
        val dungeons = tab == "Dungeons"
        val corpses = tab == "Corpses"
        val slayers = tab == "Slayers"
        val fishing = tab == "Fishing"
        val nucleus = tab == "Nucleus"
        val kuudra = tab == "Kuudra"
        val session = when {
            kuudra -> KuudraProfitTracker.showingSession
            slayers -> SlayerProfitTracker.showingSession
            fishing -> dev.ice.features.FishingProfitTracker.showingSession
            nucleus -> dev.ice.features.CrystalNucleusTracker.showingSession
            experiments -> false
            dungeons -> DungeonProfitTracker.showingSession
            corpses -> CorpseProfitTracker.showingSession
            else -> PestProfitTracker.showingSession
        }
        var bx = contentX
        val switches = if (experiments) listOf("Total" to false) else listOf("Session" to true, "Total" to false)
        for ((label, isSession) in switches) {
            val w = font.width(label) + 16
            val selected = session == isSession
            val hover = inside(mouseX, mouseY, bx, switchY, bx + w, switchY + 18)
            context.fill(bx, switchY, bx + w, switchY + 18, when {
                selected -> Theme.CONTROL_HOVER
                hover -> Theme.SECTION_HOVER
                else -> Theme.CONTROL
            })
            if (selected) context.fill(bx, switchY + 16, bx + w, switchY + 18, Theme.ACCENT)
            context.themed(font, label, bx + 8, switchY + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            hitboxes += Hitbox(bx, switchY, bx + w, switchY + 18) {
                when {
                    experiments -> {}
                    kuudra -> KuudraProfitTracker.setSession(isSession)
                    dungeons -> DungeonProfitTracker.setSession(isSession)
                    corpses -> CorpseProfitTracker.setSession(isSession)
                    slayers -> SlayerProfitTracker.setSession(isSession)
                    fishing -> dev.ice.features.FishingProfitTracker.setSession(isSession)
                    nucleus -> dev.ice.features.CrystalNucleusTracker.setSession(isSession)
                    else -> PestProfitTracker.setSession(isSession)
                }
            }
            bx += w + 4
        }
        // Price source at the bottom of the sidebar: the same setting as in the mod settings
        // (NPC only for Pests, Experiments and Dungeons sell on the Bazaar)
        val sources = when {
            experiments || dungeons || corpses || slayers || kuudra || fishing || nucleus -> listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL)
            else -> listOf(PriceData.Source.SELL_OFFER, PriceData.Source.INSTANT_SELL, PriceData.Source.NPC)
        }
        val current = when {
            experiments -> Config.profitTrackers.experiments.priceSource
            kuudra -> Config.profitTrackers.kuudra.priceSource
            dungeons -> Config.profitTrackers.dungeons.priceSource
            corpses -> Config.profitTrackers.corpses.priceSource
            slayers -> Config.profitTrackers.slayers.priceSource
            fishing -> Config.profitTrackers.fishing.priceSource
            nucleus -> Config.profitTrackers.nucleus.priceSource
            else -> Config.profitTrackers.pests.priceSource
        }
        val sx1 = panelX + 4
        val sx2 = panelX + sidebarW - 4
        var sy = panelY + panelH - 6 - sources.size * 20
        context.themed(font, "§7Price source", sx1 + 4, sy - 12, -1, false)
        for (source in sources) {
            val label = when (source) {
                PriceData.Source.SELL_OFFER -> "BZ Sell Offer"
                PriceData.Source.INSTANT_SELL -> "BZ Insta Sell"
                PriceData.Source.NPC -> "NPC Sell"
            }
            val selected = source == current
            val hover = inside(mouseX, mouseY, sx1, sy, sx2, sy + 18)
            context.fill(sx1, sy, sx2, sy + 18, when {
                selected -> Theme.CONTROL_HOVER
                hover -> Theme.SECTION_HOVER
                else -> Theme.CONTROL
            })
            if (selected) context.fill(sx1, sy, sx1 + 2, sy + 18, Theme.ACCENT)
            context.themed(font, label, sx1 + 8, sy + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            hitboxes += Hitbox(sx1, sy, sx2, sy + 18) {
                when {
                    experiments -> Config.profitTrackers.experiments.priceSource = source
                    kuudra -> Config.profitTrackers.kuudra.priceSource = source
                    dungeons -> Config.profitTrackers.dungeons.priceSource = source
                    corpses -> Config.profitTrackers.corpses.priceSource = source
                    slayers -> Config.profitTrackers.slayers.priceSource = source
                    fishing -> Config.profitTrackers.fishing.priceSource = source
                    nucleus -> Config.profitTrackers.nucleus.priceSource = source
                    else -> Config.profitTrackers.pests.priceSource = source
                }
                Config.save()
            }
            sy += 20
        }

        // Reset (shown data) - needs a second click to confirm
        val armed = System.currentTimeMillis() < resetArmedUntil
        val resetText = if (armed) "Click again to reset" else "Reset " + if (session) "session" else "total"
        val rw = font.width(resetText) + 16
        val rx = contentX + contentW - rw
        val resetHover = inside(mouseX, mouseY, rx, switchY, rx + rw, switchY + 18)
        context.fill(rx, switchY, rx + rw, switchY + 18, if (resetHover) 0xFF7A2A35.toInt() else 0xFF4A1F2A.toInt())
        context.themed(font, resetText, rx + 8, switchY + 5, Theme.TEXT, false)
        hitboxes += Hitbox(rx, switchY, rx + rw, switchY + 18) {
            if (armed) {
                when {
                    experiments -> ExperimentsProfitTracker.reset()
                    kuudra -> KuudraProfitTracker.resetShown()
                    dungeons -> DungeonProfitTracker.resetShown()
                    corpses -> CorpseProfitTracker.resetShown()
                    slayers -> SlayerProfitTracker.resetShown(slayerTab)
                    fishing -> dev.ice.features.FishingProfitTracker.resetShown(fishingTab)
                    nucleus -> dev.ice.features.CrystalNucleusTracker.resetShown()
                    else -> PestProfitTracker.resetShown()
                }
                resetArmedUntil = 0L
            } else {
                resetArmedUntil = System.currentTimeMillis() + 3000
            }
        }

        // Content (scrollable)
        context.enableScissor(contentX, contentY, contentX + contentW, contentY + contentH)
        val startY = contentY - scroll
        val endY = when (tab) {
            "Experiments" -> drawExperiments(context, startY, mouseX, mouseY)
            "Dungeons" -> drawDungeons(context, startY, mouseX, mouseY)
            "Kuudra" -> drawKuudra(context, startY, mouseX, mouseY)
            "Corpses" -> drawCorpses(context, startY, mouseX, mouseY)
            "Slayers" -> drawSlayers(context, startY, mouseX, mouseY)
            "Fishing" -> drawFishing(context, startY, mouseX, mouseY)
            "Nucleus" -> drawNucleus(context, startY, mouseX, mouseY)
            else -> drawPests(context, startY, mouseX, mouseY)
        }
        contentHeight = endY - startY
        context.disableScissor()

        // Scrollbar (drag it, or click the track to jump)
        val maxScroll = (contentHeight - contentH).coerceAtLeast(0)
        scroll = scroll.coerceIn(0, maxScroll)
        if (maxScroll > 0) {
            val barH = (contentH * contentH / contentHeight).coerceAtLeast(12)
            val barY = contentY + (contentH - barH) * scroll / maxScroll
            val trackX1 = panelX + panelW - 7
            val trackX2 = panelX + panelW - 1
            val hoverBar = draggingBar || inside(mouseX, mouseY, trackX1, contentY, trackX2, contentY + contentH)
            context.fill(panelX + panelW - 5, contentY, panelX + panelW - 3, contentY + contentH, Theme.CONTROL)
            context.fill(if (hoverBar) trackX1 + 1 else panelX + panelW - 5, barY, if (hoverBar) trackX2 - 1 else panelX + panelW - 3, barY + barH, Theme.ACCENT)
            barInfo = intArrayOf(trackX1, contentY, trackX2, contentY + contentH, barH, maxScroll)
        } else {
            barInfo = null
        }
    }

    // ---------------- Pests ----------------

    private fun drawPests(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val sum = cached("pests") { PestProfitTracker.summary() }
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        // Summary cards (2 rows x 3)
        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Pests Killed" to "§e${sum.totalKills.addSeparators()}",
            "Per Kill" to "§6${fmt(sum.perKill)}",
            "Per Hour" to "§6${fmt(sum.perHour)}",
            "Time" to "§b${if (sum.uptimeSeconds > 0) formatDuration(sum.uptimeSeconds * 1000) else "0s"}",
            "Kill Coins" to "§6${fmt(sum.coins.toDouble())}",
        )
        val cardW = (w - 8) / 3
        cards.forEachIndexed { i, (label, value) ->
            val cx = x + (i % 3) * (cardW + 4)
            val cy = y + (i / 3) * 34
            g.fill(cx, cy, cx + cardW, cy + 30, Theme.SECTION)
            g.fill(cx, cy, cx + 2, cy + 30, Theme.ACCENT_DIM)
            g.themed(font, "§7$label", cx + 8, cy + 5, -1, false)
            g.themed(font, value, cx + 8, cy + 17, -1, true)
        }
        y += 2 * 34 + 6

        if (!PriceData.hasPrices) {
            g.themed(font, PriceData.lastError?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices...", x, y, -1, false)
            y += 14
        }

        // Drops
        y = header(g, "Drops", "§7${sum.entries.size} items · §6${fmt(sum.dropsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - kill some pests!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${entry.color}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val kills = sum.totalKills.coerceAtLeast(1)
                val rate = (entry.timesGained.toDouble() / kills * 100).coerceAtMost(100.0)
                g.themed(font, "§8dropped ${entry.timesGained}x · ${"%.1f".format(rate)}%", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        y += 6

        // Pests killed by type
        y = header(g, "Pests Killed", "§e${sum.totalKills.addSeparators()} total", x, y, w)
        if (sum.kills.isEmpty()) {
            g.themed(font, "§8No pests killed yet", x + 8, y + 4, -1, false)
            y += 18
        }
        val total = sum.totalKills.coerceAtLeast(1)
        for ((pest, count) in sum.kills) {
            g.fill(x, y, x + w, y + 19, Theme.ROW)
            g.item(ItemIcons.forPest(pest), x + 3, y + 1)
            g.themed(font, "§f$pest", x + 24, y + 6, -1, false)
            // share bar
            val barX1 = x + 130
            val barX2 = x + w - 80
            if (barX2 > barX1 + 10) {
                g.fill(barX1, y + 8, barX2, y + 11, Theme.CONTROL)
                g.fill(barX1, y + 8, barX1 + ((barX2 - barX1) * count / total).toInt(), y + 11, Theme.SWITCH_ON)
            }
            val text = "§e${count.addSeparators()} §8(${count * 100 / total}%)"
            g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
            y += 20
        }
        y += 6

        // Sprays
        if (sum.sprays.isNotEmpty()) {
            y = header(g, "Sprays", "§c-${fmt(sum.sprayCost)}", x, y, w)
            for (spray in sum.sprays) {
                g.fill(x, y, x + w, y + 19, Theme.ROW)
                g.item(ItemIcons.forItem(spray.name), x + 3, y + 1)
                g.themed(font, "§a${spray.name}", x + 24, y + 6, -1, false)
                val text = "§7${spray.count}x  " + (spray.cost?.let { "§c-${fmt(it)}" } ?: "§8?")
                g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
                y += 20
            }
            y += 6
        }
        return y
    }

    // ---------------- Slayers ----------------

    /** Slayer shown in the Slayers tab (starts at the active / last quest). */
    private var slayerTab = SlayerProfitTracker.currentType()

    private fun drawSlayers(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        // Slayer type buttons
        val bw = (w - (SlayerProfitTracker.types.size - 1) * 3) / SlayerProfitTracker.types.size
        SlayerProfitTracker.types.forEachIndexed { i, type ->
            val bx = x + i * (bw + 3)
            val selected = type == slayerTab
            val hover = inside(mouseX, mouseY, bx, y, bx + bw, y + 18) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(bx, y, bx + bw, y + 18, when {
                selected -> Theme.CONTROL_HOVER
                hover -> Theme.SECTION_HOVER
                else -> Theme.CONTROL
            })
            if (selected) g.fill(bx, y + 16, bx + bw, y + 18, Theme.ACCENT)
            val label = if (font.width(type) > bw - 6) type.take(5) else type
            g.themed(font, label, bx + bw / 2 - font.width(label) / 2, y + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            if (y >= contentY && y + 18 <= contentY + contentH) hitboxes += Hitbox(bx, y, bx + bw, y + 18) { slayerTab = type; scroll = 0 }
        }
        y += 24

        val sum = cached("slayers-$slayerTab") { SlayerProfitTracker.summary(slayerTab) }
        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Bosses" to "§a${sum.bosses.addSeparators()}",
            "Per Boss" to "§6${fmt(sum.perBoss)}",
            "Items" to "§6${fmt(sum.itemsValue)}",
            if (sum.motes) "Mob Kill Motes" to "§d${fmt(sum.coins.toDouble())}" else "Mob Kill Coins" to "§6${fmt(sum.coins.toDouble())}",
            "Spawn Costs" to "§c-${fmt(sum.spawnCost.toDouble())}" + if (sum.motes) " §dMotes" else "",
        )
        val cardW = (w - 8) / 3
        cards.forEachIndexed { i, (label, value) ->
            val cx = x + (i % 3) * (cardW + 4)
            val cy = y + (i / 3) * 34
            g.fill(cx, cy, cx + cardW, cy + 30, Theme.SECTION)
            g.fill(cx, cy, cx + 2, cy + 30, Theme.ACCENT_DIM)
            g.themed(font, "§7$label", cx + 8, cy + 5, -1, false)
            g.themed(font, value, cx + 8, cy + 17, -1, true)
        }
        y += 2 * 34 + 6

        y = header(g, "Drops", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - kill some $slayerTab bosses!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${PriceData.rarityColor(entry.name)}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val rate = entry.timesGained * 100.0 / sum.bosses.coerceAtLeast(1)
                g.themed(font, "§8${entry.timesGained}x · ${"%.1f".format(rate.coerceAtMost(100.0))}%", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        return y + 6
    }

    // ---------------- Fishing ----------------

    /** Island shown in the Fishing tab (starts where you fish / the last picked). */
    private var fishingTab = dev.ice.features.FishingProfitTracker.currentIsland()

    private fun drawFishing(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val tracker = dev.ice.features.FishingProfitTracker
        val font = mc.font
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        // Island buttons (two rows: 9 islands)
        val islands = tracker.islands.entries.toList()
        val perRow = 5
        val bw = (w - (perRow - 1) * 3) / perRow
        islands.forEachIndexed { i, (island, short) ->
            val bx = x + (i % perRow) * (bw + 3)
            val by = y + (i / perRow) * 21
            val selected = island == fishingTab
            val hover = inside(mouseX, mouseY, bx, by, bx + bw, by + 18) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(bx, by, bx + bw, by + 18, when {
                selected -> Theme.CONTROL_HOVER
                hover -> Theme.SECTION_HOVER
                else -> Theme.CONTROL
            })
            if (selected) g.fill(bx, by + 16, bx + bw, by + 18, Theme.ACCENT)
            g.themed(font, short, bx + bw / 2 - font.width(short) / 2, by + 5, if (selected) Theme.TEXT else Theme.TEXT_DIM, false)
            if (by >= contentY && by + 18 <= contentY + contentH) hitboxes += Hitbox(bx, by, bx + bw, by + 18) {
                fishingTab = island
                Config.profitTrackers.fishing.selectedIsland = island
                scroll = 0
            }
        }
        y += ((islands.size + perRow - 1) / perRow) * 21 + 3

        val sum = cached("fishing-$fishingTab") { tracker.summary(fishingTab) }
        val cards = listOf(
            "Total Profit" to "§6${fmt(sum.profit)}",
            "Catches" to "§a${sum.catches.addSeparators()}",
            "Per Catch" to "§6${fmt(sum.perCatch)}",
            "Per Hour" to if (sum.seconds >= 60) "§6${fmt(sum.perHour)} §8(${dev.ice.features.SeaCreatureFeatures.formatTime(sum.seconds * 1000)})" else "§8-",
            "Fished Coins" to "§6${fmt(sum.coins.toDouble())}",
            "Mob Kill Coins" to "§6${fmt(sum.mobCoins.toDouble())}",
        )
        val cardW = (w - 8) / 3
        cards.forEachIndexed { i, (label, value) ->
            val cx = x + (i % 3) * (cardW + 4)
            val cy = y + (i / 3) * 34
            g.fill(cx, cy, cx + cardW, cy + 30, Theme.SECTION)
            g.fill(cx, cy, cx + 2, cy + 30, Theme.ACCENT_DIM)
            g.themed(font, "§7$label", cx + 8, cy + 5, -1, false)
            g.themed(font, value, cx + 8, cy + 17, -1, true)
        }
        y += 2 * 34 + 6

        y = header(g, "Drops", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - go fishing on ${tracker.islands[fishingTab] ?: fishingTab}!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${PriceData.rarityColor(entry.name)}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val rate = entry.timesGained * 100.0 / sum.catches.coerceAtLeast(1)
                g.themed(font, "§8${entry.timesGained}x · ${"%.2f".format(rate.coerceAtMost(100.0))}%", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }

        // Sea creatures caught: count and share of all your sea creatures
        val mobs = tracker.shown(fishingTab).mobs?.entries?.sortedByDescending { it.value }.orEmpty()
        val totalMobs = mobs.sumOf { it.value }
        y += 6
        y = header(g, "Sea Creatures", "§7${totalMobs.addSeparators()} caught", x, y, w)
        if (mobs.isEmpty()) {
            g.themed(font, "§8No sea creatures yet", x + 8, y + 4, -1, false)
            y += 18
        }
        for ((name, count) in mobs) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            val color = dev.ice.data.SeaCreatures.all.firstOrNull { it.name == name }?.color ?: "§f"
            g.themed(font, "$color$name", x + 8, y + 6, -1, false)
            val percent = "§e${"%.2f".format(count * 100.0 / totalMobs.coerceAtLeast(1))}%"
            val amount = "§7${count.addSeparators()}x"
            g.themed(font, percent, x + w - 6 - font.width(percent), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            y += 20
        }
        return y + 6
    }

    // ---------------- Crystal Nucleus ----------------

    private fun drawNucleus(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val tracker = dev.ice.features.CrystalNucleusTracker
        val font = mc.font
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6
        val sum = cached("nucleus") { tracker.summary() }
        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Runs" to "§a${sum.runs.addSeparators()}",
            "Per Run" to "$profitColor${fmt(sum.perRun)}",
            "Items" to "§6${fmt(sum.itemsValue)}",
            "Jungle Keys" to "§c-${fmt(sum.keyCost)}",
            (if (tracker.usesApparatus()) "Apparatus" else "Robot Parts") to "§c-${fmt(sum.partsCost)}",
        )
        val cardW = (w - 8) / 3
        cards.forEachIndexed { i, (label, value) ->
            val cx = x + (i % 3) * (cardW + 4)
            val cy = y + (i / 3) * 34
            g.fill(cx, cy, cx + cardW, cy + 30, Theme.SECTION)
            g.fill(cx, cy, cx + 2, cy + 30, Theme.ACCENT_DIM)
            g.themed(font, "§7$label", cx + 8, cy + 5, -1, false)
            g.themed(font, value, cx + 8, cy + 17, -1, true)
        }
        y += 2 * 34 + 6

        y = header(g, "Loot", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - do a Crystal Nucleus run!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${PriceData.rarityColor(entry.name)}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val rate = entry.timesGained * 100.0 / sum.runs.coerceAtLeast(1)
                g.themed(font, "§8${entry.timesGained}x · ${"%.1f".format(rate.coerceAtMost(100.0))}%", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        return y + 6
    }

    // ---------------- Corpses ----------------

    private fun drawCorpses(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val sum = cached("corpses") { CorpseProfitTracker.summary() }
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Corpses" to "§a${sum.totalCorpses.addSeparators()}",
            "Per Corpse" to "§6${fmt(sum.perCorpse)}",
        )
        val cardW = (w - 8) / 3
        cards.forEachIndexed { i, (label, value) ->
            val cx = x + i * (cardW + 4)
            g.fill(cx, y, cx + cardW, y + 30, Theme.SECTION)
            g.fill(cx, y, cx + 2, y + 30, Theme.ACCENT_DIM)
            g.themed(font, "§7$label", cx + 8, y + 5, -1, false)
            g.themed(font, value, cx + 8, y + 17, -1, true)
        }
        y += 34 + 6

        if (!PriceData.hasPrices) {
            g.themed(font, PriceData.lastError?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices...", x, y, -1, false)
            y += 14
        }

        y = header(g, "Loot", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - loot some Mineshaft corpses!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${PriceData.rarityColor(entry.name)}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val rate = entry.timesGained * 100.0 / sum.totalCorpses.coerceAtLeast(1)
                g.themed(font, "§8${entry.timesGained}x · ${"%.1f".format(rate.coerceAtMost(100.0))}%", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        y += 6

        if (sum.keys.isNotEmpty()) {
            y = header(g, "Keys Used", "§c-${fmt(sum.keyCost)}", x, y, w)
            for (key in sum.keys) {
                g.fill(x, y, x + w, y + 19, Theme.ROW)
                g.item(ItemIcons.forItem("Corpse Key"), x + 3, y + 1)
                val name = if (key.type == "Vanguard") "Skeleton Key" else "${key.type} Key"
                g.themed(font, "${CorpseProfitTracker.typeColors[key.type] ?: "§f"}$name", x + 24, y + 6, -1, false)
                val text = "§7${key.used.addSeparators()}x  §c-${fmt(key.cost)}"
                g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
                y += 20
            }
            y += 6
        }

        y = header(g, "Corpses", "§a${sum.totalCorpses.addSeparators()} total", x, y, w)
        if (sum.corpses.isEmpty()) {
            g.themed(font, "§8No corpses yet", x + 8, y + 4, -1, false)
            y += 18
        }
        val total = sum.totalCorpses.coerceAtLeast(1)
        for ((type, count) in sum.corpses) {
            g.fill(x, y, x + w, y + 19, Theme.ROW)
            g.themed(font, "${CorpseProfitTracker.typeColors[type] ?: "§f"}$type", x + 8, y + 6, -1, false)
            val barX1 = x + 70
            val barX2 = x + w - 80
            if (barX2 > barX1 + 10) {
                g.fill(barX1, y + 8, barX2, y + 11, Theme.CONTROL)
                g.fill(barX1, y + 8, barX1 + ((barX2 - barX1) * count / total).toInt(), y + 11, Theme.SWITCH_ON)
            }
            val text = "§e${count.addSeparators()}"
            g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
            y += 20
        }
        return y + 6
    }

    // ---------------- Dungeons ----------------

    private fun drawDungeons(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val sum = cached("dungeons") { DungeonProfitTracker.summary() }
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Runs" to "§a${sum.totalRuns.addSeparators()}",
            "Per Run" to "§6${fmt(sum.perRun)}",
            "Chests" to "§a${sum.totalChests.addSeparators()}",
            "Chest Cost" to "§c-${fmt(sum.totalCost)}",
            "Kismets/Keys Used" to "§d${sum.kismetsUsed.addSeparators()}§7/§9${sum.keysUsed.addSeparators()}",
        )
        val cardW = (w - 8) / 3
        cards.forEachIndexed { i, (label, value) ->
            val cx = x + (i % 3) * (cardW + 4)
            val cy = y + (i / 3) * 34
            g.fill(cx, cy, cx + cardW, cy + 30, Theme.SECTION)
            g.fill(cx, cy, cx + 2, cy + 30, Theme.ACCENT_DIM)
            g.themed(font, "§7$label", cx + 8, cy + 5, -1, false)
            g.themed(font, value, cx + 8, cy + 17, -1, true)
        }
        y += 2 * 34 + 6

        if (!PriceData.hasPrices || !dev.ice.data.AuctionData.hasPrices) {
            val error = PriceData.lastError ?: dev.ice.data.AuctionData.lastError
            g.themed(font, error?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices...", x, y, -1, false)
            y += 14
        }

        y = header(g, "Loot", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - open some dungeon chests!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${entry.color}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val source = if (entry.auction) "lowest BIN" else "Bazaar"
                g.themed(font, "§8${entry.timesGained}x · $source", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        y += 6

        y = header(g, "Runs", "§a${sum.totalRuns.addSeparators()} total", x, y, w)
        if (sum.runs.isEmpty()) {
            g.themed(font, "§8No runs yet", x + 8, y + 4, -1, false)
            y += 18
        }
        val totalRuns = sum.totalRuns.coerceAtLeast(1)
        for ((floor, count) in sum.runs) {
            g.fill(x, y, x + w, y + 19, Theme.ROW)
            g.themed(font, if (floor.startsWith("M")) "§c$floor" else "§a$floor", x + 8, y + 6, -1, false)
            val barX1 = x + 60
            val barX2 = x + w - 80
            if (barX2 > barX1 + 10) {
                g.fill(barX1, y + 8, barX2, y + 11, Theme.CONTROL)
                g.fill(barX1, y + 8, barX1 + ((barX2 - barX1) * count / totalRuns).toInt(), y + 11, Theme.SWITCH_ON)
            }
            val text = "§e${count.addSeparators()}"
            g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
            y += 20
        }
        y += 6

        if (sum.chests.isNotEmpty()) {
            y = header(g, "Chests Opened", "§a${sum.totalChests.addSeparators()}", x, y, w)
            val chestColors = mapOf("Wood" to "§f", "Gold" to "§6", "Diamond" to "§b", "Emerald" to "§2", "Obsidian" to "§5", "Bedrock" to "§8")
            for ((type, count) in sum.chests) {
                g.fill(x, y, x + w, y + 19, Theme.ROW)
                g.themed(font, "${chestColors[type] ?: "§f"}$type", x + 8, y + 6, -1, false)
                val text = "§e${count.addSeparators()}"
                g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
                y += 20
            }
            y += 6
        }
        return y
    }

    // ---------------- Kuudra ----------------

    private fun drawKuudra(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val sum = cached("kuudra") { KuudraProfitTracker.summary() }
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val rateColor = if (sum.perHour >= 0) "§6" else "§c"
        val completed = sum.runs - sum.failedRuns
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Runs" to "§a${completed.addSeparators()}" + if (sum.failedRuns > 0) " §c(${sum.failedRuns.addSeparators()} failed)" else "",
            "Profit/Hour" to "$rateColor${fmt(sum.perHour)}",
            "Chests" to "§6${sum.paidChests.addSeparators()} paid §7· §a${sum.freeChests.addSeparators()} free",
            "Avg / Best Time" to "§b${if (sum.avgRunMillis > 0) formatDuration(sum.avgRunMillis) else "-"} §7/ §a${if (sum.bestRunMillis > 0) formatDuration(sum.bestRunMillis) else "-"}",
            "Per Chest" to "§6${fmt(sum.perChest)}",
            "Key Cost" to "§c-${fmt(sum.keyCost)}",
            "Rerolls" to "§d${sum.rerolls.addSeparators()}§7/§b${sum.shardRerolls.addSeparators()} §c-${fmt(sum.rerollCost)}",
            "Crimson Essence" to "§d${sum.essence.addSeparators()}",
        )
        y += drawCards(g, cards, x, y, w)

        if (!PriceData.hasPrices || !dev.ice.data.AuctionData.hasPrices) {
            val error = PriceData.lastError ?: dev.ice.data.AuctionData.lastError
            g.themed(font, error?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices...", x, y, -1, false)
            y += 14
        }

        y = header(g, "Loot", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - open some Kuudra chests!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${entry.color}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                val source = if (entry.salvage) " · salvage" else ""
                g.themed(font, "§8${entry.timesGained}x$source", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        y += 6

        if (sum.keys.isNotEmpty()) {
            y = header(g, "Keys Used", "§c-${fmt(sum.keyCost)}", x, y, w)
            val keyColors = mapOf("Basic" to "§a", "Hot" to "§e", "Burning" to "§6", "Fiery" to "§c", "Infernal" to "§4")
            for ((tier, count) in sum.keys) {
                g.fill(x, y, x + w, y + 19, Theme.ROW)
                g.themed(font, "${keyColors[tier] ?: "§f"}$tier Kuudra Key", x + 8, y + 6, -1, false)
                val text = "§e${count.addSeparators()}"
                g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
                y += 20
            }
            y += 6
        }
        return y
    }

    // ---------------- Experiments ----------------

    private fun drawExperiments(g: GuiGraphicsExtractor, top: Int, mouseX: Int, mouseY: Int): Int {
        val font = mc.font
        val sum = cached("experiments") { ExperimentsProfitTracker.summary() }
        val fmt = PestProfitTracker::shortFormat
        var y = top
        val x = contentX
        val w = contentW - 6

        val profitColor = if (sum.profit >= 0) "§6" else "§c"
        val cards = listOf(
            "Total Profit" to "$profitColor${fmt(sum.profit)}",
            "Experiments" to "§a${sum.experimentsDone.addSeparators()}",
            "Per Experiment" to "§6${fmt(sum.perExperiment)}",
            "Enchanting Exp" to "§3${fmt(sum.xpGained.toDouble())}",
            "Total Cost" to "§c-${fmt(sum.startCost.toDouble())}" + if (sum.bitCost > 0) " §b-${fmt(sum.bitCost.toDouble())}b" else "",
        )
        y += drawCards(g, cards, x, y, w)

        if (!PriceData.hasPrices) {
            g.themed(font, PriceData.lastError?.let { "§cPrices not loaded: $it" } ?: "§7Loading prices...", x, y, -1, false)
            y += 14
        }

        y = header(g, "Rewards", "§7${sum.entries.size} items · §6${fmt(sum.itemsValue)}", x, y, w)
        if (sum.entries.isEmpty()) {
            g.themed(font, "§8Nothing yet - claim some experiment rewards!", x + 8, y + 4, -1, false)
            y += 18
        }
        for (entry in sum.entries) {
            val hover = inside(mouseX, mouseY, x, y, x + w, y + 20) && inside(mouseX, mouseY, contentX, contentY, contentX + contentW, contentY + contentH)
            g.fill(x, y, x + w, y + 19, if (hover) Theme.ROW_HOVER else Theme.ROW)
            Theme.frame(g, x, y, x + w, y + 19)
            g.item(ItemIcons.forItem(entry.name), x + 3, y + 1)
            g.themed(font, "${entry.color}${entry.name}", x + 24, y + 6, -1, false)
            val value = entry.value?.let { "§6${fmt(it)}" } ?: "§8?"
            val amount = "§7${entry.amount.addSeparators()}x"
            g.themed(font, value, x + w - 6 - font.width(value), y + 6, -1, false)
            g.themed(font, amount, x + w - 70 - font.width(amount), y + 6, -1, false)
            if (hover) {
                g.themed(font, "§8claimed ${entry.timesGained}x", x + 24 + font.width("${entry.name}  "), y + 6, -1, false)
            }
            y += 20
        }
        y += 6

        y = header(g, "Time Spent", "§b${ExperimentsProfitTracker.formatTime(sum.totalSeconds)}", x, y, w)
        if (sum.timeSpent.isEmpty()) {
            g.themed(font, "§8No experiments yet", x + 8, y + 4, -1, false)
            y += 18
        }
        val total = sum.totalSeconds.coerceAtLeast(1)
        for ((type, seconds) in sum.timeSpent) {
            g.fill(x, y, x + w, y + 19, Theme.ROW)
            g.item(ItemIcons.forItem("Enchanting Exp"), x + 3, y + 1)
            g.themed(font, "§f$type", x + 24, y + 6, -1, false)
            val barX1 = x + 130
            val barX2 = x + w - 90
            if (barX2 > barX1 + 10) {
                g.fill(barX1, y + 8, barX2, y + 11, Theme.CONTROL)
                g.fill(barX1, y + 8, barX1 + ((barX2 - barX1) * seconds / total).toInt(), y + 11, Theme.SWITCH_ON)
            }
            val text = "§b${ExperimentsProfitTracker.formatTime(seconds)}"
            g.themed(font, text, x + w - 6 - font.width(text), y + 6, -1, false)
            y += 20
        }
        y += 6
        return y
    }

    private fun header(g: GuiGraphicsExtractor, title: String, right: String, x: Int, y: Int, w: Int): Int {
        val font = mc.font
        g.fill(x, y, x + w, y + 18, Theme.SECTION)
        g.fill(x, y, x + 2, y + 18, Theme.ACCENT)
        g.themed(font, "§f§l$title", x + 8, y + 5, -1, true)
        g.themed(font, right, x + w - 6 - font.width(right), y + 5, -1, false)
        return y + 21
    }

    // ---------------- Input ----------------

    private fun inside(mx: Int, my: Int, x1: Int, y1: Int, x2: Int, y2: Int) = mx in x1 until x2 && my in y1 until y2

    override fun mouseClicked(event: MouseButtonEvent, doubled: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()
        barInfo?.let { bar ->
            if (inside(mx, my, bar[0], bar[1], bar[2], bar[3])) {
                val maxScroll = bar[5]
                val thumbY = bar[1] + (bar[3] - bar[1] - bar[4]) * scroll / maxScroll
                // Grab the thumb where it was clicked, or jump so the thumb centers on the mouse
                dragOffset = if (my in thumbY until thumbY + bar[4]) my - thumbY else bar[4] / 2
                draggingBar = true
                scrollToMouse(event.y())
                return true
            }
        }
        for (box in hitboxes.toList()) {
            if (inside(mx, my, box.x1, box.y1, box.x2, box.y2)) {
                summaries.clear()
                box.onClick()
                return true
            }
        }
        return super.mouseClicked(event, doubled)
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean {
        if (draggingBar) {
            scrollToMouse(event.y())
            return true
        }
        return super.mouseDragged(event, dragX, dragY)
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (draggingBar) {
            draggingBar = false
            return true
        }
        return super.mouseReleased(event)
    }

    override fun mouseScrolled(mouseX: Double, mouseY: Double, horizontalAmount: Double, verticalAmount: Double): Boolean {
        val maxScroll = (contentHeight - contentH).coerceAtLeast(0)
        scroll = (scroll - (verticalAmount * 20).toInt()).coerceIn(0, maxScroll)
        return true
    }

    override fun isPauseScreen() = false

    override fun onClose() {
        mc.gui.setScreen(parent)
    }
}
