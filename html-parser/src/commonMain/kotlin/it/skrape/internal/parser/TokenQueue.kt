package it.skrape.internal.parser

import it.skrape.internal.parser.text.MAX_CODE_POINT
import it.skrape.internal.parser.text.appendUnicodeScalar
import it.skrape.internal.parser.util.StringUtil
import kotlin.jvm.JvmStatic

/**
 * A character reader with helpers focusing on parsing CSS selectors.
 * API subject to changes.
 */
internal class TokenQueue(data: String) : AutoCloseable {
    val reader = CharacterReader(data)

    fun chompBalanced(open: Char, close: Char): String {
        val accum = StringBuilder()
        var depth = 1
        require(matchChomp(open)) { "Expected '$open'" }
        var escaped = false
        var quote: Char? = null
        var literal = false

        while (!isEmpty()) {
            val c = consume()
            when {
                escaped -> {
                    literal = regexLiteral(c, literal)
                    escaped = false
                }
                c == ESC -> escaped = true
                literal -> Unit
                quote != null -> if (quote == c) quote = null
                c == '\'' || c == '"' -> quote = c
                c == open -> depth++
                c == close -> depth--
            }
            if (depth == 0) break
            accum.append(c)
        }
        val out = accum.toString()
        require(depth == 0) { "Did not find balanced marker at '$out'" }
        return out
    }

    private fun regexLiteral(escape: Char, previous: Boolean) = when (escape) {
        'Q' -> true
        'E' -> false
        else -> previous
    }

    fun consumeElementSelector(): String = consumeEscapedCssIdentifier()

    fun consumeCssIdentifier(): String {
        require(!isEmpty()) { "CSS identifier expected, but end of input found" }
        val identifier = reader.consumeMatching(::isIdent)
        val c = current()
        if (c != ESC && c != UNICODE_NULL) {
            return identifier
        }
        val out = StringBuilder(identifier)
        while (!isEmpty() && isIdentifierPart(current())) {
            if (!appendIdentifierChar(out)) break
        }
        return out.toString()
    }

    private fun isIdentifierPart(c: Char) = isIdent(c) || c == ESC || c == UNICODE_NULL

    private fun appendIdentifierChar(out: StringBuilder): Boolean {
        val c = current()
        when {
            isIdent(c) -> out.append(consume())
            c == UNICODE_NULL -> {
                advance()
                out.append(REPLACEMENT)
            }
            c == ESC -> {
                advance()
                if (!isEmpty() && isNewline(current())) {
                    reader.unconsume()
                    return false
                }
                consumeCssEscapeSequenceInto(out)
            }
            else -> error("Invalid identifier character")
        }
        return true
    }

    private fun consumeCssEscapeSequenceInto(out: StringBuilder) {
        if (isEmpty()) {
            out.append(REPLACEMENT)
            return
        }
        val firstEsc = consume()
        if (!StringUtil.isHexDigit(firstEsc)) {
            out.append(firstEsc)
        } else {
            reader.unconsume()
            val hex = reader.consumeMatching({ StringUtil.isHexDigit(it) }, 6)
            val cp = hex.toIntOrNull(16) ?: throw IllegalArgumentException("Invalid escape sequence: $hex")
            if (isValidCodePoint(cp)) out.appendUnicodeScalar(cp) else out.append(REPLACEMENT)
            if (!isEmpty()) {
                val c2 = current()
                if (c2 == '\r') {
                    advance()
                    if (!isEmpty() && current() == '\n') advance()
                } else if (c2 == ' ' || c2 == '\t' || isNewline(c2)) {
                    advance()
                }
            }
        }
    }

    private fun consumeEscapedCssIdentifier(): String {
        val sb = StringBuilder()
        while (!isEmpty()) {
            val c = current()
            if (c == ESC) {
                advance()
                if (!isEmpty()) sb.append(consume())
            } else if (current().isLetterOrDigit() || c in ELEMENT_SELECTOR_CHARS) {
                sb.append(c)
                advance()
            } else break
        }
        return sb.toString()
    }

    override fun toString(): String = reader.toString()

    override fun close() {
        reader.close()
    }

    companion object {
        private const val HEX_RADIX = 16
        private const val ESC: Char = '\\'
        private const val HYPHEN_MINUS: Char = '-'
        private const val UNICODE_NULL: Char = '\u0000'
        private const val REPLACEMENT: Char = '\uFFFD'
        private val ELEMENT_SELECTOR_CHARS = charArrayOf('*', '|', '_', '-')

        @JvmStatic
        fun unescape(input: String): String {
            if (!input.contains(ESC)) return input
            val out = StringBuilder()
            var last: Char = 0.toChar()
            for (c in input) {
                if (c == ESC) {
                    if (last == ESC) {
                        out.append(c)
                        last = 0.toChar()
                        continue
                    }
                } else {
                    out.append(c)
                }
                last = c
            }
            return out.toString()
        }

        @JvmStatic
        fun escapeCssIdentifier(input: String): String {
            if (input.isEmpty()) return input
            val out = StringBuilder()
            val q = TokenQueue(input)
            val firstChar = q.current()
            when {
                firstChar == HYPHEN_MINUS -> {
                    q.advance()
                    if (q.isEmpty()) appendEscaped(out, HYPHEN_MINUS) else {
                        out.append(HYPHEN_MINUS)
                        if (StringUtil.isDigit(q.current())) appendEscapedCodepoint(out, q.consume())
                    }
                }

                StringUtil.isDigit(firstChar) -> appendEscapedCodepoint(out, q.consume())
            }
            while (!q.isEmpty()) {
                val c = q.consume()
                when {
                    c == UNICODE_NULL -> out.append(REPLACEMENT)
                    c <= '\u001F' || c == '\u007F' -> appendEscapedCodepoint(out, c)
                    isIdent(c) -> out.append(c)
                    else -> appendEscaped(out, c)
                }
            }
            q.close()
            return out.toString()
        }

        private fun appendEscaped(out: StringBuilder, c: Char) {
            out.append(ESC).append(c)
        }

        private fun appendEscapedCodepoint(out: StringBuilder, c: Char) {
            out.append(ESC).append(c.code.toString(HEX_RADIX)).append(' ')
        }

        private fun isNonAscii(c: Char): Boolean = c >= '\u0080'
        private fun isIdentStart(c: Char): Boolean = c == '_' || StringUtil.isAsciiLetter(c) || isNonAscii(c)
        private fun isIdent(c: Char): Boolean = c == HYPHEN_MINUS || StringUtil.isDigit(c) || isIdentStart(c)
        private fun isNewline(c: Char): Boolean = c == '\n' || c == '\r' || c == '\u000C'
        private fun isValidCodePoint(codePoint: Int): Boolean =
            codePoint in 1..MAX_CODE_POINT && codePoint !in Char.MIN_SURROGATE.code..Char.MAX_SURROGATE.code
    }
}
