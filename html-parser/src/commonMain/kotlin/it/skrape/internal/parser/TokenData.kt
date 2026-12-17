package it.skrape.internal.parser

import it.skrape.internal.parser.text.appendUnicodeScalar

/** Keep a single text run as-is. Reuse a bounded buffer locally for split runs. */
internal class TokenData {
    private var value: String? = null
    private var builder: StringBuilder? = null
    private var spare: StringBuilder? = null

    fun set(str: String) {
        reset()
        value = str
    }

    fun append(str: String) {
        if (hasData()) buffer().append(str) else value = str
    }

    fun append(c: Char) {
        if (hasData()) buffer().append(c) else value = c.toString()
    }

    fun append(codepoints: IntArray) {
        for (codepoint in codepoints) appendUnicodeScalar(codepoint)
    }

    fun appendUnicodeScalar(codepoint: Int) {
        if (hasData()) {
            buffer().appendUnicodeScalar(codepoint)
        } else if (codepoint <= Char.MAX_VALUE.code) {
            value = codepoint.toChar().toString()
        } else {
            value = buildString(2) { appendUnicodeScalar(codepoint) }
        }
    }

    private fun buffer(): StringBuilder {
        builder?.let { return it }
        val text = checkNotNull(value)
        val current = spare ?: StringBuilder(text.length + 16)
        spare = null
        builder = current
        value = null
        return current.append(text)
    }

    fun hasData(): Boolean = builder != null || value != null

    fun reset() {
        builder?.let {
            if (it.length <= MAX_REUSABLE_LENGTH) spare = it.clear()
            builder = null
        }
        value = null
    }

    fun value(): String {
        val text = builder?.toString() ?: return value.orEmpty()
        reset()
        value = text
        return text
    }

    override fun toString(): String = builder?.toString() ?: value.orEmpty()

    private companion object {
        const val MAX_REUSABLE_LENGTH = 8192
    }
}
