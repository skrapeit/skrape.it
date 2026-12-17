package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.nodes.Document.OutputSettings
import it.skrape.internal.parser.text.appendUnicodeScalar
import it.skrape.internal.parser.text.binarySearch
import it.skrape.internal.parser.text.codePointValueAt
import it.skrape.internal.parser.util.StringUtil

internal object Entities {
    const val FOR_TEXT = 0x1
    const val FOR_ATTRIBUTE = 0x2
    const val NORMALISE = 0x4
    const val TRIM_LEADING = 0x8
    const val TRIM_TRAILING = 0x10

    private const val HEX_RADIX = 16
    private const val RADIX = 36
    private const val ENTITY_COUNT = 2125
    private val names = arrayOfNulls<String>(ENTITY_COUNT)
    private val first = IntArray(ENTITY_COUNT)
    private val second = IntArray(ENTITY_COUNT)
    private val legacy = EntitiesData.LEGACY_NAMES.split(' ').toSet()
    private val longestFirst = legacy.sortedByDescending { it.length }

    init {
        var count = 0
        for (entry in EntitiesData.FULL_POINTS.splitToSequence('&')) {
            val value = entry.substringAfter('=')
            names[count] = entry.substringBefore('=')
            first[count] = value.substringBefore(',').toInt(RADIX)
            if (',' in value) second[count] = value.substringAfter(',').toInt(RADIX)
            count++
        }
        check(count == ENTITY_COUNT) { "Unexpected count of entities loaded" }
    }

    fun isBaseNamedEntity(name: String): Boolean = name in legacy

    /** Fill the tokenizer's reusable buffer with zero, one or two decoded code points. */
    fun codepointsForName(name: String, codepoints: IntArray): Int {
        val index = names.binarySearch(name)
        if (index < 0) return 0
        codepoints[0] = first[index]
        codepoints[1] = second[index]
        return if (codepoints[1] == 0) 1 else 2
    }

    fun findPrefix(input: String): String = longestFirst.firstOrNull { input.startsWith(it) }.orEmpty()

    fun escape(accum: Appendable, data: String, out: OutputSettings, options: Int) {
        val normalize = options and NORMALISE != 0
        var skipSpace = options and TRIM_LEADING != 0
        var pendingSpace = false
        var offset = 0
        while (offset < data.length) {
            val point = data.codePointValueAt(offset)
            offset += if (point > Char.MAX_VALUE.code) 2 else 1
            if (normalize && StringUtil.isWhitespace(point)) {
                if (!skipSpace) pendingSpace = true
                continue
            }
            if (pendingSpace) accum.append(' ')
            pendingSpace = false
            skipSpace = false
            appendEscaped(accum, point, out, options)
        }
        if (pendingSpace && options and TRIM_TRAILING == 0) accum.append(' ')
    }

    private fun appendEscaped(accum: Appendable, point: Int, out: OutputSettings, options: Int) {
        if (point > Char.MAX_VALUE.code) {
            accum.appendUnicodeScalar(point)
            return
        }
        val c = point.toChar()
        when (c) {
            '&' -> accum.append("&amp;")
            '<' -> accum.append("&lt;")
            '>' -> accum.append("&gt;")
            '"' -> if (options and FOR_ATTRIBUTE != 0) accum.append("&quot;") else accum.append(c)
            '\u00A0' -> accum.append(if (out == OutputSettings.XML) "&#xa0;" else "&nbsp;")
            '\t', '\n', '\r' -> accum.append(c)            else -> appendCharacter(accum, c, out)
        }
    }

    private fun appendCharacter(accum: Appendable, c: Char, out: OutputSettings) {
        when {
            out == OutputSettings.XML && !isXmlCharacter(c) -> Unit
            c < ' ' || c.isSurrogate() -> accum.append("&#x").append(c.code.toString(HEX_RADIX)).append(';')
            else -> accum.append(c)
        }
    }

    private fun isXmlCharacter(c: Char): Boolean = c in ' '..'\uD7FF' || c in '\uE000'..'\uFFFD'
}
