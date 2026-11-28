package io.github.meet46.omnibar

import java.math.BigDecimal
import java.math.RoundingMode

/** Result of evaluating the input as math. */
sealed interface MathResult {
    /** [gstAmount] is set for the GST forms ("1000 gst 18", "1000 - gst 18"). */
    data class Success(val value: Double, val gstAmount: Double? = null) : MathResult
    data class Error(val message: String) : MathResult
    /** Not a calculation (letters, or a plain number with no operator) → treat as text. */
    data object NotMath : MathResult
}

/**
 * Hand-written recursive-descent calculator (no eval, no ScriptEngine, no libraries).
 *
 *     expr    := term (('+' | '-') term)*
 *     term    := factor (('*' | '/') factor)*
 *     factor  := ('+' | '-') factor | primary ['%']
 *     primary := number | '(' expr ')'
 *
 * "A + B%" = A·(1 + B/100), "A - B%" = A·(1 − B/100), any other "B%" = B/100.
 * "A gst B" / "A + gst B" adds GST; "A - gst B" removes it from a GST-inclusive price.
 * Never throws.
 */
object MathEvaluator {

    const val DIVIDE_BY_ZERO = "Can't divide by zero"
    const val INCOMPLETE = "Incomplete expression"
    const val TOO_LARGE = "Number too large"

    private val COMMA_IN_NUMBER = Regex("""(?<=\d),(?=\d)""")
    private val TIMES_X = Regex("""(?<=[\d.)])\s*x\s*(?=[\d.(])""")
    private val LETTER = Regex("""[a-z]""")
    private val GST_WORD = Regex("""\bgst\b""")
    private val REMOVE_GST = Regex("""^(.+?)\s*-\s*gst\s*(.*)$""")
    private val ADD_GST = Regex("""^(.+?)\s*\+?\s*gst\s*(.*)$""")
    private val HAS_OPERATOR = Regex("""[+\-*/%]""")

    fun evaluate(input: String): MathResult {
        val text = normalize(input)
        if (text.isEmpty()) return MathResult.NotMath
        if (LETTER.containsMatchIn(GST_WORD.replace(text, " "))) return MathResult.NotMath
        val hasGst = GST_WORD.containsMatchIn(text)
        if (!hasGst && !HAS_OPERATOR.containsMatchIn(text)) return MathResult.NotMath

        return try {
            if (hasGst) evaluateGst(text) else finish(Parser(text).parseAll(), null)
        } catch (e: MathException) {
            MathResult.Error(e.message ?: INCOMPLETE)
        } catch (_: Exception) {
            MathResult.Error(INCOMPLETE)
        }
    }

    /** Lowercase, trim, "×"/"x" between numbers → "*", "÷" → "/", "1,850" → "1850". */
    fun normalize(input: String): String {
        var text = input.lowercase().trim()
            .replace('×', '*')
            .replace('÷', '/')
        text = COMMA_IN_NUMBER.replace(text, "")
        text = TIMES_X.replace(text, "*")
        return text
    }

    private fun evaluateGst(text: String): MathResult {
        REMOVE_GST.matchEntire(text)?.let { match ->
            val (amount, rate) = operands(match)
            val result = amount / (1 + rate / 100)
            return finish(result, amount - result)
        }
        ADD_GST.matchEntire(text)?.let { match ->
            val (amount, rate) = operands(match)
            return finish(amount * (1 + rate / 100), amount * rate / 100)
        }
        throw MathException(INCOMPLETE)
    }

    private fun operands(match: MatchResult): Pair<Double, Double> {
        val left = match.groupValues[1]
        val right = match.groupValues[2]
        if (left.isBlank() || right.isBlank()) throw MathException(INCOMPLETE)
        if (GST_WORD.containsMatchIn(left) || GST_WORD.containsMatchIn(right)) throw MathException(INCOMPLETE)
        return Parser(left).parseAll() to Parser(right).parseAll()
    }

    private fun finish(value: Double, gst: Double?): MathResult {
        if (!value.isFinite() || (gst != null && !gst.isFinite())) return MathResult.Error(TOO_LARGE)
        return MathResult.Success(value, gst)
    }

    // ---- Formatting -------------------------------------------------------------------------

    /** Preview: "= 2,183.00", or "= 1,180.00 · GST 180.00". */
    fun preview(result: MathResult.Success): String {
        val main = "= ${formatIndian(result.value)}"
        return if (result.gstAmount != null) "$main · GST ${formatIndian(result.gstAmount)}" else main
    }

    /** Indian digit grouping with 2 decimals: 100000 → "1,00,000.00". */
    fun formatIndian(value: Double): String {
        val rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP)
        val negative = rounded.signum() < 0
        val plain = rounded.abs().toPlainString()
        val dot = plain.indexOf('.')
        val whole = plain.substring(0, dot)
        val decimals = plain.substring(dot)
        val grouped = if (whole.length <= 3) {
            whole
        } else {
            val head = whole.substring(0, whole.length - 3)
            val tail = whole.substring(whole.length - 3)
            head.reversed().chunked(2).joinToString(",").reversed() + "," + tail
        }
        return (if (negative) "-" else "") + grouped + decimals
    }

    /** Clipboard value: no grouping, 2 decimals max, trailing zeros removed ("2183", "847.46"). */
    fun clipboardValue(value: Double): String {
        val rounded = BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros()
        if (rounded.signum() == 0) return "0"
        return rounded.toPlainString()
    }

    // ---- Parser -----------------------------------------------------------------------------

    private class MathException(message: String) : Exception(message)

    /** A term's value; [percentOf] is B when the whole term was a bare "B%". */
    private class Value(val number: Double, val percentOf: Double? = null)

    private class Parser(private val text: String) {
        private var pos = 0

        fun parseAll(): Double {
            skipSpaces()
            if (pos >= text.length) throw MathException(INCOMPLETE)
            val value = expr()
            skipSpaces()
            if (pos < text.length) throw MathException(INCOMPLETE)
            return value
        }

        private fun expr(): Double {
            var acc = term().number
            while (true) {
                skipSpaces()
                val op = peek()
                if (op != '+' && op != '-') return acc
                pos++
                val rhs = term()
                val percent = rhs.percentOf
                acc = when {
                    percent != null && op == '+' -> acc * (1 + percent / 100)
                    percent != null -> acc * (1 - percent / 100)
                    op == '+' -> acc + rhs.number
                    else -> acc - rhs.number
                }
            }
        }

        private fun term(): Value {
            val first = factor()
            var acc = first.number
            var single = true
            while (true) {
                skipSpaces()
                val op = peek()
                if (op != '*' && op != '/') break
                pos++
                single = false
                val rhs = factor().number
                acc = if (op == '*') {
                    acc * rhs
                } else {
                    if (rhs == 0.0) throw MathException(DIVIDE_BY_ZERO)
                    acc / rhs
                }
            }
            return if (single) first else Value(acc)
        }

        private fun factor(): Value {
            skipSpaces()
            return when (peek()) {
                '+' -> {
                    pos++
                    factor()
                }
                '-' -> {
                    pos++
                    val inner = factor()
                    Value(-inner.number, inner.percentOf?.let { -it })
                }
                else -> {
                    val value = primary()
                    skipSpaces()
                    if (peek() == '%') {
                        pos++
                        Value(value / 100, percentOf = value)
                    } else {
                        Value(value)
                    }
                }
            }
        }

        private fun primary(): Double {
            skipSpaces()
            val c = peek() ?: throw MathException(INCOMPLETE)
            if (c == '(') {
                pos++
                val value = expr()
                skipSpaces()
                if (peek() != ')') throw MathException(INCOMPLETE)
                pos++
                return value
            }
            return number()
        }

        private fun number(): Double {
            val start = pos
            var dots = 0
            while (pos < text.length && (text[pos].isDigit() || text[pos] == '.')) {
                if (text[pos] == '.') dots++
                pos++
            }
            val token = text.substring(start, pos)
            if (token.isEmpty() || token == "." || dots > 1) throw MathException(INCOMPLETE)
            return token.toDoubleOrNull() ?: throw MathException(INCOMPLETE)
        }

        private fun peek(): Char? = if (pos < text.length) text[pos] else null

        private fun skipSpaces() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }
    }
}
