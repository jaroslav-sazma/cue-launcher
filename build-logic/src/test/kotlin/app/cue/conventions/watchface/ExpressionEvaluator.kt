package app.cue.conventions.watchface

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.floor
import kotlin.math.roundToLong

// Just enough of the Watch Face Format's arithmetic expressions to run what the generator writes:
// numbers, quoted ids read as numbers, data sources given as values, + - * / %, comparisons,
// && || !, ?: and six functions.
class ExpressionEvaluator(private val values: Map<String, Double> = emptyMap()) {
    private lateinit var tokens: List<String>
    private var position = 0

    fun evaluate(expression: String): Double {
        tokens = TOKEN.findAll(expression).map { it.value }.filter { it.isNotBlank() }.toList()
        position = 0
        val result = ternary()
        check(position == tokens.size) { "unparsed rest in $expression: ${tokens.drop(position)}" }
        return result
    }

    private fun ternary(): Double {
        val condition = or()
        if (peek() != "?") return condition
        next()
        val yes = ternary()
        expect(":")
        val no = ternary()
        return if (condition != 0.0) yes else no
    }

    private fun or(): Double = binary(::and, "||") { a, b -> bool(a != 0.0 || b != 0.0) }

    private fun and(): Double = binary(::comparison, "&&") { a, b -> bool(a != 0.0 && b != 0.0) }

    private fun comparison(): Double {
        var left = additive()
        while (peek() in COMPARISONS) {
            val operator = next()
            val right = additive()
            left = bool(
                when (operator) {
                    "==" -> left == right
                    "!=" -> left != right
                    "<" -> left < right
                    "<=" -> left <= right
                    ">" -> left > right
                    else -> left >= right
                },
            )
        }
        return left
    }

    private fun additive(): Double {
        var left = multiplicative()
        while (peek() == "+" || peek() == "-") {
            left = if (next() == "+") left + multiplicative() else left - multiplicative()
        }
        return left
    }

    private fun multiplicative(): Double {
        var left = unary()
        while (peek() == "*" || peek() == "/" || peek() == "%") {
            val operator = next()
            val right = unary()
            left = when (operator) {
                "*" -> left * right
                "/" -> left / right
                else -> left % right
            }
        }
        return left
    }

    private fun unary(): Double = when (peek()) {
        "-" -> { next(); -unary() }
        "!" -> { next(); bool(unary() == 0.0) }
        else -> primary()
    }

    private fun primary(): Double {
        val token = next()
        return when {
            token == "(" -> ternary().also { expect(")") }
            token.startsWith("[") -> requireNotNull(values[token]) { "no value for $token" }
            token in FUNCTIONS -> {
                expect("(")
                val arguments = mutableListOf(ternary())
                while (peek() == ",") {
                    next()
                    arguments += ternary()
                }
                expect(")")
                when (token) {
                    "floor" -> floor(arguments[0])
                    "round" -> arguments[0].roundToLong().toDouble()
                    "abs" -> abs(arguments[0])
                    "asin" -> asin(arguments[0])
                    "deg" -> Math.toDegrees(arguments[0])
                    else -> arguments[0].coerceIn(arguments[1], arguments[2])
                }
            }
            token.startsWith("\"") -> token.trim('"').toDouble()
            else -> token.toDouble()
        }
    }

    private fun binary(operand: () -> Double, operator: String, combine: (Double, Double) -> Double): Double {
        var left = operand()
        while (peek() == operator) {
            next()
            left = combine(left, operand())
        }
        return left
    }

    private fun bool(value: Boolean) = if (value) 1.0 else 0.0

    private fun peek() = tokens.getOrNull(position)

    private fun next() = tokens[position++]

    private fun expect(token: String) = check(next() == token) { "expected $token" }

    private companion object {
        val TOKEN = Regex("""\[[A-Za-z0-9_.]+]|"\d+"|\d+(\.\d+)?|[a-z]+|==|!=|<=|>=|&&|\|\||[-+*/%<>!?:(),]|\s+""")
        val COMPARISONS = setOf("==", "!=", "<", "<=", ">", ">=")
        val FUNCTIONS = setOf("floor", "round", "abs", "clamp", "asin", "deg")
    }
}
