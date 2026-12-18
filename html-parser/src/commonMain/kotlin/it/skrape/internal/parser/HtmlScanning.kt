package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil.isHexDigit

internal fun CharacterReader.consumeData(): String = scanWhile { it != '<' && it != '&' && it != '\u0000' }

internal fun CharacterReader.consumeRawData(): String = scanWhile { it != '<' && it != '\u0000' }

internal fun CharacterReader.consumeAttributeQuoted(quote: Char): String =
    scanWhile { it != quote && it != '&' && it != '\u0000' }

internal fun CharacterReader.consumeTagName(): String = scanWhile {
    when (it) {
        '\t', '\n', '\u000c', '\r', ' ', '/', '>' -> false
        else -> true
    }
}

internal fun CharacterReader.consumeAttributeName(): String = scanWhile {
    when (it) {
        '\t', '\n', '\u000c', '\r', ' ', '"', '\'', '/', '<', '=', '>', '?' -> false
        else -> true
    }
}

internal fun CharacterReader.consumeUnquotedValue(): String = scanWhile {
    when (it) {
        '\u0000', '\t', '\n', '\u000c', '\r', ' ', '"', '&', '\'', '<', '=', '>', '`' -> false
        else -> true
    }
}

internal fun CharacterReader.consumeLetterSequence(): String = scanWhile { it.isLetter() }

internal fun CharacterReader.consumeLetterThenDigitSequence(): String {
    val start = bufPos
    while (matchesAsciiAlpha()) advance()
    while (matchesDigit()) advance()
    return cachedString(start, bufPos)
}

internal fun CharacterReader.consumeHexSequence(): String = scanWhile { isHexDigit(it) }

internal fun CharacterReader.consumeDigitSequence(): String = scanWhile { it in '0'..'9' }

internal fun CharacterReader.nestedCommentStart(): Boolean {
    val opener = "<!--"
    return diagnostics != null && bufPos >= opener.length &&
        charBuf.regionMatches(bufPos - opener.length, opener, 0, opener.length)
}
