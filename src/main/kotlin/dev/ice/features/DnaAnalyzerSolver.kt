package dev.ice.features

import dev.ice.Ice.mc
import dev.ice.config.Config
import dev.ice.data.SkyBlockData
import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen

/**
 * Farming -> DNA Analyzer Solver (port of SkyHanni DnaAnalyzerSolver), greenhouse menus "... DNA":
 * a 9x4 board (slots 9..44) of red / yellow / blue / green DNA pieces; every column can be reordered by swapping
 * two pieces, and neighbouring columns have to connect (each color next to the same color, straight or one row off).
 * The cheapest solution is found per column permutation (dynamic programming, like SkyHanni); the next swap is
 * highlighted green. Block Close Button (slot 49) and Hide tooltips (slots 9..44) like SkyHanni.
 * SkyHanni's "Use Middle Click" isn't ported: it changes the click that is sent.
 */
object DnaAnalyzerSolver : Listener {
    private val config get() = Config.farming.dnaSolver

    /** SkyHanni repo constant "dna_solver_allows_ends" (true): the first and last columns may be changed too. */
    private const val ALLOW_ENDS = true
    private const val ROWS = 4
    private const val UNREACHABLE = 1_000

    private enum class Color { RED, GREEN, BLUE, YELLOW }

    private var inMenu = false
    private var fake = false
    private var boardKey: List<Color>? = null
    /** Swaps (column, row a) <-> (column, row b), the next one last. */
    private var swaps: List<Triple<Int, Int, Int>> = emptyList()

    private fun active() = config.enabled && inMenu && !fake

    private val permutations: List<List<Int>> by lazy {
        val result = mutableListOf<List<Int>>()
        fun gen(a: MutableList<Int>, l: Int) {
            if (l == ROWS) { result += a.toList(); return }
            for (i in l until ROWS) {
                a[l] = a[i].also { a[i] = a[l] }
                gen(a, l + 1)
                a[l] = a[i].also { a[i] = a[l] }
            }
        }
        gen(mutableListOf(0, 1, 2, 3), 0)
        result
    }

    override fun onTick(ticks: Int) {
        val screen = mc.gui.screen() as? AbstractContainerScreen<*>
        val title = screen?.let { SkyBlockData.stripColor(it.title.string).trim() }
        val now = title != null && title.endsWith(" DNA") && config.enabled
        if (!now) {
            if (inMenu) { inMenu = false; fake = false; boardKey = null; swaps = emptyList() }
            return
        }
        if (!inMenu) { inMenu = true; fake = false }
        readBoard(screen)
    }

    private fun colorOf(stack: net.minecraft.world.item.ItemStack): Color? {
        val name = SkyBlockData.stripColor(stack.hoverName.string).trim()
        if (!name.startsWith("DNA")) return null
        return when (DungeonProfitTracker.colorOf(stack.hoverName)) {
            "§c" -> Color.RED
            "§e" -> Color.YELLOW
            "§9" -> Color.BLUE
            "§a" -> Color.GREEN
            else -> null
        }
    }

    private fun readBoard(screen: AbstractContainerScreen<*>) {
        val slots = screen.menu.slots
        if (slots.size < 45 + 36) return
        val board = List(9) { MutableList(ROWS) { Color.GREEN } }
        val flat = ArrayList<Color>(36)
        for (i in 9..44) {
            val stack = slots[i].item
            if (stack.isEmpty) return
            val color = colorOf(stack) ?: run { fake = true; return }
            board[i % 9][i / 9 - 1] = color
            flat += color
        }
        if (flat == boardKey) return
        boardKey = flat
        // Every color once per column, otherwise the menu isn't fully loaded yet
        if (board.any { it.toSet().size != it.size }) { swaps = emptyList(); return }
        swaps = solve(board)
    }

    private fun canConnect(a: List<Color>, b: List<Color>): Boolean {
        for (r in 0 until ROWS) {
            val v = a[r]
            if (b[r] == v) continue
            if (r > 0 && b[r - 1] == v) continue
            if (r < ROWS - 1 && b[r + 1] == v) continue
            return false
        }
        return true
    }

    private fun minSwaps(from: List<Color>, to: List<Color>): Pair<Int, List<Pair<Int, Int>>> {
        val pos = IntArray(ROWS)
        for (i in 0 until ROWS) pos[from.indexOf(to[i])] = i
        val visited = BooleanArray(ROWS)
        val result = mutableListOf<Pair<Int, Int>>()
        var cost = 0
        for (i in 0 until ROWS) {
            if (visited[i]) continue
            var cur = i
            val cycle = mutableListOf<Int>()
            while (!visited[cur]) { visited[cur] = true; cycle += cur; cur = pos[cur] }
            if (cycle.size > 1) {
                cost += cycle.size - 1
                for (k in 1 until cycle.size) result += cycle[0] to cycle[k]
            }
        }
        return cost to result
    }

    private fun solve(board: List<List<Color>>): List<Triple<Int, Int, Int>> {
        val first = if (ALLOW_ENDS) 0 else 1
        val last = if (ALLOW_ENDS) board.lastIndex else board.lastIndex - 1
        val count = last - first + 1
        val perms = permutations
        val dp = Array(count) { IntArray(perms.size) { UNREACHABLE } }
        val parent = Array(count) { IntArray(perms.size) { -1 } }
        val cost = Array(count) { IntArray(perms.size) }
        val swapMap = Array(count) { arrayOfNulls<List<Pair<Int, Int>>>(perms.size) }
        for (i in 0 until count) {
            val column = board[first + i]
            for (p in perms.indices) {
                val (c, s) = minSwaps(column, perms[p].map { column[it] })
                cost[i][p] = c
                swapMap[i][p] = s
            }
        }
        for (p in perms.indices) {
            val perm = perms[p].map { board[first][it] }
            if (!ALLOW_ENDS && !canConnect(board[0], perm)) continue
            dp[0][p] = cost[0][p]
        }
        for (i in 1 until count) {
            for (p in perms.indices) {
                val cur = perms[p].map { board[first + i][it] }
                for (q in perms.indices) {
                    if (dp[i - 1][q] == UNREACHABLE) continue
                    val prev = perms[q].map { board[first + i - 1][it] }
                    if (!canConnect(prev, cur)) continue
                    val value = dp[i - 1][q] + cost[i][p]
                    if (value < dp[i][p]) { dp[i][p] = value; parent[i][p] = q }
                }
            }
        }
        var best = UNREACHABLE
        var end = -1
        for (p in perms.indices) {
            val perm = perms[p].map { board[last][it] }
            if (!ALLOW_ENDS && !canConnect(perm, board.last())) continue
            if (dp[count - 1][p] < best) { best = dp[count - 1][p]; end = p }
        }
        if (end == -1) return emptyList()
        val result = mutableListOf<Triple<Int, Int, Int>>()
        var i = count - 1
        var cur = end
        while (i >= 0 && cur >= 0) {
            for ((a, b) in swapMap[i][cur].orEmpty()) result += Triple(first + i, a, b)
            cur = parent[i][cur]
            i--
        }
        return result
    }

    fun register() {
        ItemTooltipCallback.EVENT.register { _, _, _, lines ->
            if (!active() || !config.hideTooltips) return@register
            val screen = mc.gui.screen() as? AbstractContainerScreen<*> ?: return@register
            val hovered = hoveredSlot(screen) ?: return@register
            if (hovered in 9..44) lines.clear()
        }
        val hooked = java.util.Collections.newSetFromMap(java.util.WeakHashMap<Screen, Boolean>())
        ScreenEvents.AFTER_INIT.register { _, screen, _, _ ->
            if (screen !is AbstractContainerScreen<*> || !hooked.add(screen)) return@register
            ScreenEvents.afterBackground(screen).register { s, g, _, _, _ -> runCatching { draw(s, g) } }
            ScreenMouseEvents.allowMouseClick(screen).register { s, event ->
                if (!active() || !config.blockClose) return@register true
                val container = s as? AbstractContainerScreen<*> ?: return@register true
                DungeonProfitTracker.slotAt(container, event.x(), event.y()) != 49
            }
        }
    }

    private fun hoveredSlot(screen: AbstractContainerScreen<*>): Int? {
        val window = mc.window
        val x = mc.mouseHandler.xpos() * window.guiScaledWidth / window.screenWidth
        val y = mc.mouseHandler.ypos() * window.guiScaledHeight / window.screenHeight
        return DungeonProfitTracker.slotAt(screen, x, y)
    }

    private fun draw(screen: Screen, g: GuiGraphicsExtractor) {
        if (!active()) return
        val (column, a, b) = swaps.lastOrNull() ?: return
        val container = screen as? AbstractContainerScreen<*> ?: return
        val left = leftField?.getInt(container) ?: return
        val top = topField?.getInt(container) ?: return
        for (row in listOf(a, b)) {
            val slot = container.menu.slots.getOrNull(column + (row + 1) * 9) ?: continue
            g.fill(left + slot.x, top + slot.y, left + slot.x + 16, top + slot.y + 16, 0xC855FF55.toInt())
        }
    }

    private val leftField by lazy { field("leftPos") }
    private val topField by lazy { field("topPos") }

    private fun field(name: String) = runCatching {
        AbstractContainerScreen::class.java.getDeclaredField(name).apply { isAccessible = true }
    }.getOrNull()
}
