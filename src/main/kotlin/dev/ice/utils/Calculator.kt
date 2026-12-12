package dev.ice.utils

import java.util.Locale

/** Math in the Inventory Search field: + - * x / ( ), k m b t suffixes ("2.5m/64"). */
object Calculator {
    private val operators = mapOf("+" to (1 to false), "-" to (1 to false), "*" to (2 to false), "x" to (2 to false), "/" to (2 to false), "u-" to (3 to true))

    fun evaluate(expr: String): Double? {
        if (expr.isBlank() || expr.none { it.isDigit() }) return null
        val tokens = ArrayList<String>()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            when {
                c.isWhitespace() -> i++
                (c == '+' || c == '-') && (tokens.isEmpty() || tokens.last() == "(" || tokens.last() in operators) -> {
                    if (c == '-') tokens += "u-"
                    i++
                }
                c.isDigit() || c == '.' -> {
                    val start = i
                    while (i < expr.length && (expr[i].isDigit() || expr[i] == '.')) i++
                    if (i < expr.length && expr[i].lowercaseChar() in "kmbt") i++
                    tokens += expr.substring(start, i)
                }
                c in "+-*x/()" -> { tokens += c.toString(); i++ }
                else -> return null
            }
        }
        val output = ArrayList<String>()
        val stack = ArrayDeque<String>()
        for (token in tokens) {
            when {
                parseNumber(token) != null -> output += token
                token == "(" -> stack.addFirst(token)
                token == ")" -> {
                    while (stack.isNotEmpty() && stack.first() != "(") output += stack.removeFirst()
                    if (stack.isEmpty() || stack.removeFirst() != "(") return null
                }
                token in operators -> {
                    val (prec, rightAssoc) = operators.getValue(token)
                    while (stack.isNotEmpty() && stack.first() in operators) {
                        val top = operators.getValue(stack.first()).first
                        if (top > prec || (top == prec && !rightAssoc)) output += stack.removeFirst() else break
                    }
                    stack.addFirst(token)
                }
                else -> return null
            }
        }
        while (stack.isNotEmpty()) {
            val token = stack.removeFirst()
            if (token == "(" || token == ")") return null
            output += token
        }
        val values = ArrayDeque<Double>()
        for (token in output) {
            val number = parseNumber(token)
            when {
                number != null -> values.addFirst(number)
                token == "u-" -> { if (values.isEmpty()) return null; values.addFirst(-values.removeFirst()) }
                token in operators -> {
                    if (values.size < 2) return null
                    val b = values.removeFirst()
                    val a = values.removeFirst()
                    values.addFirst(when (token) {
                        "+" -> a + b
                        "-" -> a - b
                        "x", "*" -> a * b
                        "/" -> if (b == 0.0) return null else a / b
                        else -> return null
                    })
                }
                else -> return null
            }
        }
        return values.singleOrNull()?.takeIf { Math.abs(it) <= Double.MAX_VALUE }
    }

    private fun parseNumber(token: String): Double? {
        if (token.isEmpty()) return null
        val multiplier = when (token.last().lowercaseChar()) {
            'k' -> 1e3; 'm' -> 1e6; 'b' -> 1e9; 't' -> 1e12; else -> 1.0
        }
        val digits = if (multiplier == 1.0) token else token.dropLast(1)
        return digits.toDoubleOrNull()?.times(multiplier)
    }

    fun format(value: Double): String =
        if (value == Math.floor(value) && Math.abs(value) < 1e15) String.format(Locale.ROOT, "%,.0f", value)
        else String.format(Locale.ROOT, "%,.2f", value)
}
