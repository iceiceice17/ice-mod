package dev.ice.features

import dev.ice.config.Config
import dev.ice.config.EnchantColorsConfig
import dev.ice.data.EnchantData
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent
import net.minecraft.network.chat.Style
import net.minecraft.network.chat.TextColor

/**
 * Inventory -> Enchant Colors: enchantments in item tooltips colored by level (max / above good / good / below),
 * optionally with levels as numbers and the max level bold. Ultimate enchants keep Hypixel's look.
 */
object EnchantColors {
    private val config get() = Config.inventory.enchantColors
    private val enchantLine = Regex("(?<enchant>[A-Za-z][A-Za-z '\\-]+?) (?<level>[IVXLCDM]+|\\d+)(?=,\\s*|\\)|$| [\\d,]+$)")
    private val roman = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)

    private class Run(val text: String, val style: Style)

    fun levelOf(text: String): Int {
        text.toIntOrNull()?.let { return it }
        var total = 0
        for (i in text.indices) {
            val value = roman[text[i]] ?: return 0
            val next = if (i + 1 < text.length) roman[text[i + 1]] ?: 0 else 0
            total += if (value < next) -value else value
        }
        return total
    }

    private fun runsOf(line: Component): List<Run> =
        line.toFlatList().mapNotNull { part -> part.string.takeIf { it.isNotEmpty() }?.let { Run(it, part.style) } }

    private fun slice(runs: List<Run>, from: Int, to: Int): List<Run> {
        val out = ArrayList<Run>()
        var offset = 0
        for (run in runs) {
            val start = offset
            val end = offset + run.text.length
            offset = end
            if (end <= from || start >= to) continue
            val lo = (from - start).coerceAtLeast(0)
            val hi = (to - start).coerceAtMost(run.text.length)
            if (hi > lo) out += Run(run.text.substring(lo, hi), run.style)
        }
        return out
    }

    fun recolor(line: Component, config: EnchantColorsConfig = this.config): Component? {
        val runs = runsOf(line)
        if (runs.isEmpty()) return null
        val text = runs.joinToString("") { it.text }
        if (text.isEmpty()) return null
        var result: MutableComponent? = null
        var cursor = 0
        for (match in enchantLine.findAll(text)) {
            val name = match.groups["enchant"]?.value ?: continue
            val info = EnchantData.info(name) ?: continue
            if (info.ultimate) continue
            val levelText = match.groups["level"]?.value ?: continue
            val level = levelOf(levelText)
            if (level <= 0) continue
            val builder = result ?: Component.empty().also { result = it }
            for (r in slice(runs, cursor, match.range.first)) builder.append(Component.literal(r.text).withStyle(r.style))
            val shown = if (config.levelsAsNumbers) level.toString() else levelText
            builder.append(Component.literal("${info.loreName} $shown").withStyle(styleFor(info, level, config)))
            cursor = match.range.last + 1
        }
        val builder = result ?: return null
        for (r in slice(runs, cursor, text.length)) builder.append(Component.literal(r.text).withStyle(r.style))
        return builder
    }

    private fun styleFor(info: EnchantData.Info, level: Int, config: EnchantColorsConfig): Style {
        val band = EnchantData.band(info, level)
        val argb = when (band) {
            EnchantData.Band.MAX -> config.maxColor.current()
            EnchantData.Band.HIGH -> config.highColor.current()
            EnchantData.Band.NORMAL -> config.normalColor.current()
            EnchantData.Band.BAD -> config.badColor.current()
        }
        return Style.EMPTY.withColor(TextColor.fromRgb(argb and 0xFFFFFF)).withBold(config.boldMaxLevel && band == EnchantData.Band.MAX)
    }

    /** All tooltip lines but the name. */
    fun apply(lines: MutableList<Component>, config: EnchantColorsConfig = this.config) {
        if (!config.enabled || lines.size < 2) return
        for (i in 1 until lines.size) recolor(lines[i], config)?.let { lines[i] = it }
    }
}
