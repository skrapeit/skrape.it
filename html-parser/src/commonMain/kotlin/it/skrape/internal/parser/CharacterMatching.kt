package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.util.StringUtil.isAsciiLetter

internal fun CharacterReader.matches(c: Char): Boolean = !isEmpty() && charBuf[bufPos] == c

internal fun CharacterReader.matches(seq: String): Boolean = charBuf.regionMatches(bufPos, seq, 0, seq.length)

internal fun CharacterReader.matchesIgnoreCase(seq: String): Boolean =
    seq.length <= bufLength - bufPos && seq.indices.all {
        seq[it].uppercaseChar() == charBuf[bufPos + it].uppercaseChar()
    }

internal fun CharacterReader.matchesAny(vararg seq: Char): Boolean = !isEmpty() && charBuf[bufPos] in seq

internal fun CharacterReader.matchesAnySorted(seq: CharArray): Boolean {
    return !isEmpty() && seq.contains(charBuf[bufPos])
}

/**
 * Checks if the current pos matches an ascii alpha (A-Z a-z) per https://infra.spec.whatwg.org/#ascii-alpha
 * @return if it matches or not
 */
internal fun CharacterReader.matchesXmlNameStart(): Boolean = !isEmpty() && charBuf.startsXmlName(bufPos)

internal fun CharacterReader.matchesAsciiAlpha(): Boolean {
    if (isEmpty()) return false
    return isAsciiLetter(charBuf[bufPos])
}

internal fun CharacterReader.matchesDigit(): Boolean {
    if (isEmpty()) return false
    return StringUtil.isDigit(charBuf[bufPos])
}

internal fun CharacterReader.matchConsume(seq: String): Boolean {
    return if (matches(seq)) {
        bufPos += seq.length
        true
    } else {
        false
    }
}

/** The three DOCTYPE keywords use ASCII case folding, including in malformed input. */
internal fun CharacterReader.matchDoctypeKeyword(uppercase: String): Boolean {
    val matched = uppercase.length <= bufLength - bufPos && uppercase.indices.all {
        val c = charBuf[bufPos + it]
        (if (c in 'a'..'z') c.uppercaseChar() else c) == uppercase[it]
    }
    if (matched) bufPos += uppercase.length
    return matched
}

internal fun CharacterReader.matchConsumeIgnoreCase(seq: String): Boolean {
    return if (matchesIgnoreCase(seq)) {
        bufPos += seq.length
        true
    } else {
        false
    }
}
