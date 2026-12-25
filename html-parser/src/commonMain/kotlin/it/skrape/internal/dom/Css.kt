package it.skrape.internal.dom

private const val HEX_RADIX = 16
private const val CLASS_SEPARATORS = " \t\n\u000C\r"
private val asciiWhitespace = Regex("[$CLASS_SEPARATORS]+")

internal fun Char.isClassSeparator(): Boolean = this in CLASS_SEPARATORS

internal fun classTokens(value: String): Set<String> =
    value.split(asciiWhitespace).filterTo(linkedSetOf()) { it.isNotEmpty() }

/** CSS identifiers are shared by generated paths and DSL filters. */
internal fun escapeCssIdentifier(input: String): String = buildString(input.length) {
    input.forEachIndexed { index, char ->
        when {
            char == '\u0000' -> append('\uFFFD')
            char <= '\u001F' || char == '\u007F' || input.isLeadingDigit(index) ->
                append('\\').append(char.code.toString(HEX_RADIX)).append(' ')
            char.isCssIdentifierChar() && input != "-" -> append(char)
            else -> append('\\').append(char)
        }
    }
}

private fun String.isLeadingDigit(index: Int): Boolean =
    this[index] in '0'..'9' && (index == 0 || index == 1 && first() == '-')

internal fun Char.isCssIdentifierChar(): Boolean =
    this == '-' || this == '_' || this in '0'..'9' || this in 'a'..'z' || this in 'A'..'Z' || this >= '\u0080'

/** Match only the opening delimiter's own kind. For example, '[' is plain text in :contains([New). */
internal fun CharSequence.cssBlockEnd(start: Int, close: Char): Int {
    val open = this[start]
    var depth = 1
    var quote: Char? = null
    var literal = false
    var index = start + 1
    while (index < length) {
        val char = this[index++]
        when {
            char == '\\' && index < length -> when (this[index++]) {
                'Q' -> literal = true
                'E' -> literal = false
            }
            literal -> Unit
            quote != null -> if (quote == char) quote = null
            char == '\'' || char == '"' -> quote = char
            char == open -> depth++
            char == close && --depth == 0 -> return index - 1
        }
    }
    return length
}
