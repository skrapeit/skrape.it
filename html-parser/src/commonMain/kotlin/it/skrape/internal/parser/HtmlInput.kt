package it.skrape.internal.parser

/**
 * HTML input preprocessing happens before character references are resolved. Keep reader
 * offsets and diagnostics in the same coordinate system, including after CRLF pairs.
 * Most inputs need no copy. Otherwise compact a single private buffer in place.
 */
internal fun normalizeLineBreaks(input: String): CharSequence {
    var read = input.indexOf('\r')
    if (read < 0) return input
    val chars = input.toCharArray()
    var write = read
    while (read < chars.size) {
        val c = chars[read++]
        if (c == '\r') {
            if (read < chars.size && chars[read] == '\n') read++
            chars[write++] = '\n'
        } else {
            chars[write++] = c
        }
    }
    return HtmlInput(chars, write)
}

private class HtmlInput(private val chars: CharArray, override val length: Int) : CharSequence {
    override fun get(index: Int): Char {
        if (index !in indices) throw IndexOutOfBoundsException("Index $index outside input of length $length")
        return chars[index]
    }

    override fun subSequence(startIndex: Int, endIndex: Int): String {
        if (endIndex > length) throw IndexOutOfBoundsException("End $endIndex exceeds input length $length")
        return chars.concatToString(startIndex, endIndex)
    }

    override fun toString(): String = subSequence(0, length)
}
