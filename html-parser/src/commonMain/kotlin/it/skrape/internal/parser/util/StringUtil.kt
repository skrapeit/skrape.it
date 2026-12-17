package it.skrape.internal.parser.util

import it.skrape.internal.parser.text.binarySearch

internal object StringUtil {
    private const val MAX_INDENT = 30
    private val spaces = Array(MAX_INDENT + 1) { " ".repeat(it) }

    fun padding(width: Int): String = spaces[width.coerceAtMost(MAX_INDENT)]

    fun isBlank(string: String?): Boolean = string == null || string.all { isWhitespace(it.code) }

    fun isNumeric(string: String): Boolean = string.isNotEmpty() && string.all(::isDigit)

    // HTML whitespace excludes NBSP, but extracted text treats it as a space.
    fun isWhitespace(c: Int): Boolean = when (c) {
        ' '.code, '\t'.code, '\n'.code, '\u000C'.code, '\r'.code -> true
        else -> false
    }

    fun isActuallyWhitespace(c: Int): Boolean = isWhitespace(c) || c == '\u00A0'.code

    fun isInvisibleChar(c: Int): Boolean = c == '\u200B'.code || c == '\u00AD'.code

    fun normaliseWhitespace(string: String): String = buildString(string.length) {
        appendNormalisedWhitespace(this, string, stripLeading = false)
    }

    fun appendNormalisedWhitespace(accum: StringBuilder, string: String, stripLeading: Boolean) {
        var skipSpace = stripLeading
        // Every character we change is in the BMP. Other UTF-16 units pass through unchanged.
        for (c in string) {
            when {
                isActuallyWhitespace(c.code) -> {
                    if (!skipSpace) accum.append(' ')
                    skipSpace = true
                }
                !isInvisibleChar(c.code) -> {
                    accum.append(c)
                    skipSpace = false
                }
            }
        }
    }

    fun inSorted(needle: String, haystack: Array<out String>): Boolean = haystack.binarySearch(needle) >= 0

    fun resolve(baseUrl: String, relUrl: String): String =
        URLUtil.resolve(baseUrl.withoutControls(), relUrl.withoutControls())

    private fun String.withoutControls(): String = if (none { it < ' ' }) this else filter { it >= ' ' }

    fun isAsciiLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'
    fun isDigit(c: Char): Boolean = c in '0'..'9'
    fun isHexDigit(c: Char): Boolean = isDigit(c) || c in 'a'..'f' || c in 'A'..'F'
}
