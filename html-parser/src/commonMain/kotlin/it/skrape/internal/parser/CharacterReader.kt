package it.skrape.internal.parser

/** Cursor over a single normalized document or fragment. Offsets count UTF-16 code units. */
internal class CharacterReader(input: CharSequence) : AutoCloseable {
    var charBuf = input
        private set
    val bufLength get() = charBuf.length
    var bufPos = 0
    private val cache = StringCache()
    private var bufMark = -1

    internal var diagnostics: HtmlDiagnostics? = null
    internal val offset: Int get() = bufPos

    fun cachedString(start: Int, end: Int) = cache.slice(charBuf, start, end)

    internal fun report(code: String, delta: Int = 0) {
        diagnostics?.report(code, bufPos + delta)
    }

    /** Replace the consumed prefix with the host's input, keeping the unread suffix in order. */
    internal fun insertMarkup(markup: String) {
        check(diagnostics == null && bufMark == -1)
        val inserted = normalizeLineBreaks(markup)
        charBuf = buildString {
            append(inserted)
            append(charBuf, bufPos, bufLength)
        }
        bufPos = 0
    }

    override fun close() {
        cache.clear()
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

    override fun toString(): String {
        if (bufLength - bufPos < 0) return ""
        return charBuf.substring(bufPos)
    }

    companion object {
        const val EOF: Char = (-1).toChar()
    }
}

internal fun CharacterReader.isEmpty(): Boolean = bufPos >= bufLength

internal fun CharacterReader.current(): Char = if (isEmpty()) CharacterReader.EOF else charBuf[bufPos]

internal fun CharacterReader.consume(): Char = current().also { bufPos++ }

internal fun CharacterReader.unconsume() {
    check(bufPos > 0)
    bufPos--
}

internal fun CharacterReader.advance() {
    bufPos++
}
