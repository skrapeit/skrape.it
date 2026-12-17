package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.util.StringUtil.isAsciiLetter
import it.skrape.internal.parser.util.StringUtil.isHexDigit

/** Cursor over a single normalized document or fragment. Offsets count UTF-16 code units. */
internal class CharacterReader(private var charBuf: CharSequence) : AutoCloseable {
    private var bufLength = charBuf.length
    private var bufPos = 0
    private var bufMark = -1

    internal var diagnostics: HtmlDiagnostics? = null
    internal val offset: Int get() = bufPos

    internal fun report(code: String, delta: Int = 0) {
        diagnostics?.report(code, bufPos + delta)
    }

    internal fun nestedCommentStart(): Boolean =
        bufPos >= 4 && charBuf.regionMatches(bufPos - 4, "<!--", 0, 4)

    // Per-reader short-string cache. A collision replaces one entry.
    private var ascii = arrayOfNulls<String>(ASCII_SIZE)
    private var stringCache = arrayOfNulls<String>(STRING_CACHE_SIZE)

    private fun cachedString(start: Int, end: Int): String {
        val length = end - start
        if (length == 0) return ""
        if (length > MAX_CACHED_LENGTH) return charBuf.substring(start, end)

        val input = charBuf
        val first = input[start]
        if (length == 1 && first.code < ASCII_SIZE) {
            return ascii[first.code] ?: first.toString().also { ascii[first.code] = it }
        }
        // Sampling keeps lookup constant time. A hit still requires full equality.
        val hash = ((length * HASH_MULTIPLIER + first.code) * HASH_MULTIPLIER +
            input[start + length / 2].code) * HASH_MULTIPLIER + input[end - 1].code
        val slot = hash and (STRING_CACHE_SIZE - 1)
        val cached = stringCache[slot]
        if (cached != null && cached.length == length && input.matchesAt(start, cached)) return cached
        return input.substring(start, end).also { stringCache[slot] = it }
    }

    private fun CharSequence.matchesAt(start: Int, expected: String): Boolean {
        for (i in expected.indices) if (this[start + i] != expected[i]) return false
        return true
    }

    /** Replace the consumed prefix with the host's input, keeping the unread suffix in order. */
    internal fun insertMarkup(markup: String) {
        check(diagnostics == null && bufMark == -1)
        val inserted = normalizeLineBreaks(markup)
        charBuf = buildString {
            append(inserted)
            append(charBuf, bufPos, bufLength)
        }
        bufLength = charBuf.length
        bufPos = 0
    }

    override fun close() {
        ascii = emptyArray()
        stringCache = emptyArray()
        diagnostics = null
        charBuf = ""
    }

    fun mark() {
        bufMark = bufPos
    }

    fun unmark() {
        bufMark = -1
    }

    fun rewindToMark() {
        check(bufMark >= 0)

        bufPos = bufMark
        unmark()
    }

    fun isEmpty(): Boolean = bufPos >= bufLength

    fun current(): Char = if (isEmpty()) EOF else charBuf[bufPos]

    fun consume(): Char = current().also { bufPos++ }

    fun unconsume() {
        check(bufPos > 0)
        bufPos--
    }

    /**
     * Moves the current position by one.
     */
    fun advance() {
        bufPos++
    }

    private fun consumeUntil(index: Int): String {
        val start = bufPos
        bufPos = if (index < 0) bufLength else index
        return cachedString(start, bufPos)
    }

    fun consumeTo(c: Char): String = consumeUntil(charBuf.indexOf(c, bufPos))

    fun consumeTo(seq: String): String = consumeUntil(charBuf.indexOf(seq, bufPos))

    fun consumeMatching(matches: (Char) -> Boolean): String = scanWhile(matches = matches)

    fun consumeMatching(matches: (Char) -> Boolean, maxLength: Int): String =
        scanWhile(minOf(maxLength, bufLength - bufPos) + bufPos, matches)

    // Keep each delimiter test in the scanning loop. Most documents can use String directly.
    private inline fun scanWhile(limit: Int = bufLength, matches: (Char) -> Boolean): String {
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

    fun consumeToAny(vararg chars: Char): String = scanWhile { it !in chars }

    fun consumeData(): String = scanWhile { it != '<' && it != '&' && it != '\u0000' }

    fun consumeRawData(): String = scanWhile { it != '<' && it != '\u0000' }

    fun consumeAttributeQuoted(quote: Char): String =
        scanWhile { it != quote && it != '&' && it != '\u0000' }

    fun consumeTagName(): String = scanWhile {
        when (it) {
            '\t', '\n', '\u000c', '\r', ' ', '/', '>' -> false
            else -> true
        }
    }

    fun consumeAttributeName(): String = scanWhile {
        when (it) {
            '\t', '\n', '\u000c', '\r', ' ', '"', '\'', '/', '<', '=', '>', '?' -> false
            else -> true
        }
    }

    fun consumeUnquotedValue(): String = scanWhile {
        when (it) {
            '\u0000', '\t', '\n', '\u000c', '\r', ' ', '"', '&', '\'', '<', '=', '>', '`' -> false
            else -> true
        }
    }

    fun consumeToEnd(): String {
        val data = cachedString(bufPos.coerceAtMost(bufLength), bufLength)
        bufPos = bufLength
        return data
    }

    fun consumeLetterSequence(): String = scanWhile { it.isLetter() }

    fun consumeLetterThenDigitSequence(): String {
        val start = bufPos
        while (matchesAsciiAlpha()) advance()
        while (matchesDigit()) advance()
        return cachedString(start, bufPos)
    }

    fun consumeHexSequence(): String = scanWhile { isHexDigit(it) }

    fun consumeDigitSequence(): String = scanWhile { it in '0'..'9' }

    fun matches(c: Char): Boolean = !isEmpty() && charBuf[bufPos] == c

    fun matches(seq: String): Boolean {
        val scanLength = seq.length
        if (scanLength > bufLength - bufPos) return false
        for (offset in 0 until scanLength) if (seq[offset] != charBuf[bufPos + offset]) return false
        return true
    }

    fun matchesIgnoreCase(seq: String): Boolean {
        val scanLength = seq.length
        if (scanLength > bufLength - bufPos) return false

        for (offset in 0..<scanLength) {
            var scan = seq[offset]
            var target = charBuf[bufPos + offset]
            if (scan == target) continue

            scan = scan.uppercaseChar()
            target = target.uppercaseChar()
            if (scan != target) return false
        }
        return true
    }

    /**
    Tests if the next character in the queue matches any of the characters in the sequence, case sensitively.
    @param seq list of characters to check for
    @return true if any matched, false if none did
     */
    fun matchesAny(vararg seq: Char): Boolean {
        if (isEmpty()) return false

        val c = charBuf[bufPos]
        for (seek in seq) {
            if (seek == c) return true
        }
        return false
    }

    fun matchesAnySorted(seq: CharArray): Boolean {
        return !isEmpty() && seq.contains(charBuf[bufPos])
    }

    /**
     * Checks if the current pos matches an ascii alpha (A-Z a-z) per https://infra.spec.whatwg.org/#ascii-alpha
     * @return if it matches or not
     */
    fun matchesXmlNameStart(): Boolean = !isEmpty() && charBuf.startsXmlName(bufPos)

    fun matchesAsciiAlpha(): Boolean {
        if (isEmpty()) return false
        return isAsciiLetter(charBuf[bufPos])
    }

    fun matchesDigit(): Boolean {
        if (isEmpty()) return false
        return StringUtil.isDigit(charBuf[bufPos])
    }

    fun matchConsume(seq: String): Boolean {
        return if (matches(seq)) {
            bufPos += seq.length
            true
        } else {
            false
        }
    }

    /** The three DOCTYPE keywords use ASCII case folding, including in malformed input. */
    internal fun matchDoctypeKeyword(uppercase: String): Boolean {
        if (uppercase.length > bufLength - bufPos) return false
        for (i in uppercase.indices) {
            val c = charBuf[bufPos + i]
            val folded = if (c in 'a'..'z') c.uppercaseChar() else c
            if (folded != uppercase[i]) return false
        }
        bufPos += uppercase.length
        return true
    }

    fun matchConsumeIgnoreCase(seq: String): Boolean {
        return if (matchesIgnoreCase(seq)) {
            bufPos += seq.length
            true
        } else {
            false
        }
    }

    override fun toString(): String {
        if (bufLength - bufPos < 0) return ""
        return charBuf.substring(bufPos)
    }

    companion object {
        private const val ASCII_SIZE = 128
        private const val HASH_MULTIPLIER = 31
        private const val STRING_CACHE_SIZE = 1024
        private const val MAX_CACHED_LENGTH = 12
        const val EOF: Char = (-1).toChar()
    }
}
