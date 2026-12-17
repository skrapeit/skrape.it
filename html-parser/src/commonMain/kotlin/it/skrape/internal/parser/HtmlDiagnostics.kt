package it.skrape.internal.parser

/** A tokenizer diagnostic or unacknowledged self-closing tag. One-based lines and UTF-16 columns after newline normalization. */
internal data class HtmlParseError(
    val code: String,
    val line: Int,
    val column: Int,
    val endLine: Int = line,
    val endColumn: Int = column,
)

/** Only created for an explicitly tracked parse. Walk the consumed input once, including bulk reads. */
internal class HtmlDiagnostics(
    private val source: CharSequence,
    private val limit: Int,
    private val errors: MutableList<HtmlParseError>,
) {
    private var cursor = 0
    private var inspected = -1
    private var line = 1
    private var column = 1
    private var acknowledged = false
    private var tagLine = 1
    private var tagColumn = 1

    private fun add(code: String) {
        if (errors.size < limit) errors.add(HtmlParseError(code, line, column))
    }

    private fun inspect() {
        if (cursor >= source.length || cursor == inspected) return
        inspected = cursor
        val ch = source[cursor]
        val next = source.getOrNull(cursor + 1)
        val cp = if (ch.isHighSurrogate() && next != null && next.isLowSurrogate()) {
            0x10000 + ((ch.code - 0xD800) shl 10) + next.code - 0xDC00
        } else ch.code
        when {
            cp in 0xD800..0xDFFF -> add("surrogate-in-input-stream")
            isNoncharacter(cp) -> add("noncharacter-in-input-stream")
            isControl(cp) -> add("control-character-in-input-stream")
        }
    }

    fun advanceTo(offset: Int, cdata: Boolean = false) {
        if (errors.size >= limit) return
        val end = minOf(source.length, offset)
        while (cursor < end) {
            inspect()
            val ch = source[cursor++]
            if (ch == '\u0000' && !cdata) add("unexpected-null-character")
            if (ch == '\n') {
                line++
                column = 1
            } else {
                if (ch.isHighSurrogate() && source.getOrNull(cursor)?.isLowSurrogate() == true) {
                    cursor++
                    column++
                }
                column++
            }
        }
    }

    fun report(code: String, offset: Int) {
        if (errors.size >= limit) return
        advanceTo(offset)
        inspect()
        add(code)
    }

    fun acknowledgeSolidus() {
        acknowledged = true
    }

    fun startTag() {
        acknowledged = false
        tagLine = line
        tagColumn = column - 1
    }

    fun checkSolidus() {
        if (!acknowledged && errors.size < limit) {
            errors.add(HtmlParseError("non-void-html-element-start-tag-with-trailing-solidus", tagLine, tagColumn, line, column))
        }
    }

    fun reference(value: Int, offset: Int) {
        val issue = when {
            value !in 0..0x10FFFF -> "character-reference-outside-unicode-range"
            value == 0 -> "null-character-reference"
            value in 0xD800..0xDFFF -> "surrogate-character-reference"
            isNoncharacter(value) -> "noncharacter-character-reference"
            isControl(value) || value == 13 -> "control-character-reference"
            else -> return
        }
        report(issue, offset)
    }

    private fun isNoncharacter(cp: Int) = cp in 0xFDD0..0xFDEF || (cp and 0xFFFF) >= 0xFFFE

    private fun isControl(cp: Int) = cp in 1..8 || cp == 11 || cp in 14..31 || cp in 0x7F..0x9F
}
