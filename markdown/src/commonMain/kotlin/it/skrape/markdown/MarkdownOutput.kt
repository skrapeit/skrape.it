package it.skrape.markdown

/** Delay separators so empty and hidden nodes do not leave trailing blank lines. */
internal class MarkdownOutput(private val limit: Int) {
    private val value = StringBuilder()
    private var separator = ""
    var leadingSpace: Boolean = false
        private set
    val trailingSpace: Boolean get() = separator == " "
    val length: Int get() = value.length

    fun space() {
        if (value.isEmpty()) leadingSpace = true
        if (separator.isEmpty()) separator = " "
    }

    fun line() {
        if (separator != "\n\n") separator = "\n"
    }

    fun paragraph() {
        separator = "\n\n"
    }

    fun hardBreak() {
        if (value.isNotEmpty() && (separator.isEmpty() || trailingSpace)) separator = "  \n"
    }

    fun text(text: String) {
        for (c in text) {
            if (c.isWhitespace()) {
                space()
            } else {
                // Prevent a renderer from decoding an HTML character reference a second time.
                flush(escapePrevious = if (c == '#' || c.isLetter()) '&' else null)
                if (value.needsEscape(c)) append('\\')
                append(c)
            }
        }
    }

    fun literal(text: String, startsLink: Boolean = false) {
        if (text.isEmpty()) return
        // A literal exclamation mark followed by a generated link would create an image.
        flush(escapePrevious = if (startsLink) '!' else null)
        checkLength(text.length)
        value.append(text)
    }

    fun destination(url: String) {
        literal("](")
        for (c in url) {
            when (c) {
                '(' -> literal("%28")
                ')' -> literal("%29")
                '<' -> literal("%3C")
                '>' -> literal("%3E")
                '"' -> literal("%22")
                ' ' -> literal("%20")
                '&' -> literal("&amp;")
                else -> append(c)
            }
        }
        append(')')
    }

    private fun flush(escapePrevious: Char? = null) {
        if (value.isNotEmpty()) {
            if (separator.isEmpty() && value.last() == escapePrevious) {
                checkLength(1)
                value.insert(value.lastIndex, '\\')
            }
            checkLength(separator.length)
            value.append(separator)
        }
        separator = ""
    }

    private fun append(c: Char) {
        checkLength(1)
        value.append(c)
    }

    private fun checkLength(count: Int) {
        require(count <= limit - length) { "Markdown exceeds $limit UTF-16 code units" }
    }

    override fun toString(): String = value.toString()
}

private const val MAX_ORDERED_DIGITS = 9

private fun CharSequence.needsEscape(c: Char): Boolean = when (c) {
    '\\', '*', '_', '`', '[', ']', '<', '>', '~', '|' -> true
    '#', '+', '-', '=' -> isEmpty() || last() == '\n'
    '.', ')' -> endsInListNumber()
    else -> false
}

private fun CharSequence.endsInListNumber(): Boolean {
    var start = length
    while (start > 0 && length - start < MAX_ORDERED_DIGITS && this[start - 1] in '0'..'9') start--
    return start < length && (start == 0 || this[start - 1] == '\n')
}
