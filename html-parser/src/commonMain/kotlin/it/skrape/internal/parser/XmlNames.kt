package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil.isAsciiLetter
import it.skrape.internal.parser.util.StringUtil.isDigit

// XML 1.0, productions 4 and 4a. A supplementary name character spans two UTF-16 units.
internal fun CharSequence.startsXmlName(index: Int): Boolean = when (val c = this[index]) {
    ':', '_', in '\u00C0'..'\u00D6', in '\u00D8'..'\u00F6', in '\u00F8'..'\u02FF',
    in '\u0370'..'\u037D', in '\u037F'..'\u1FFF', in '\u200C'..'\u200D', in '\u2070'..'\u218F',
    in '\u2C00'..'\u2FEF', in '\u3001'..'\uD7FF', in '\uF900'..'\uFDCF', in '\uFDF0'..'\uFFFD' -> true
    in '\uD800'..'\uDB7F' -> getOrNull(index + 1)?.isLowSurrogate() == true
    else -> isAsciiLetter(c)
}

internal fun String.isXmlName(): Boolean {
    var index = 0
    while (index < length) {
        val c = this[index]
        val valid = if (index == 0) startsXmlName(0) else when (c) {
            '-', '.', '\u00B7', in '\u0300'..'\u036F', in '\u203F'..'\u2040' -> true
            else -> isDigit(c) || startsXmlName(index)
        }
        if (!valid) return false
        index += if (c.isHighSurrogate()) 2 else 1
    }
    return isNotEmpty()
}
