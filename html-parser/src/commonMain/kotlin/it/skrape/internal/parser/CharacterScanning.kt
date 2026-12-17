package it.skrape.internal.parser

private fun CharacterReader.consumeUntil(index: Int): String {
    val start = bufPos
    bufPos = if (index < 0) bufLength else index
    return cachedString(start, bufPos)
}

internal fun CharacterReader.consumeTo(c: Char): String = consumeUntil(charBuf.indexOf(c, bufPos))

internal fun CharacterReader.consumeTo(seq: String): String = consumeUntil(charBuf.indexOf(seq, bufPos))

internal fun CharacterReader.consumeMatching(matches: (Char) -> Boolean): String = scanWhile(matches = matches)

internal fun CharacterReader.consumeMatching(matches: (Char) -> Boolean, maxLength: Int): String =
    scanWhile(minOf(maxLength, bufLength - bufPos) + bufPos, matches)

// Keep each delimiter test in the scanning loop. Most documents can use String directly.
internal inline fun CharacterReader.scanWhile(limit: Int = bufLength, matches: (Char) -> Boolean): String {
    val input = charBuf
    val start = bufPos
    var end = start
    if (input is String) {
        while (end < limit && matches(input[end])) end++
    } else {
        while (end < limit && matches(input[end])) end++
    }
    bufPos = end
    return if (start == end) "" else cachedString(start, end)
}

internal fun CharacterReader.consumeToAny(vararg chars: Char): String = scanWhile { it !in chars }

internal fun CharacterReader.consumeToEnd(): String {
    val data = cachedString(bufPos.coerceAtMost(bufLength), bufLength)
    bufPos = bufLength
    return data
}
