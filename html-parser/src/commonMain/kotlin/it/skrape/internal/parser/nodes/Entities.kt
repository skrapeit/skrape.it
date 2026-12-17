@file:OptIn(ExperimentalStdlibApi::class)

package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.helper.Validate
import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.util.StringUtil

import it.skrape.internal.parser.nodes.Document.OutputSettings

import it.skrape.internal.parser.nodes.Entities.EscapeMode.base
import it.skrape.internal.parser.nodes.Entities.EscapeMode.extended
import it.skrape.internal.parser.CharacterReader

import it.skrape.internal.parser.text.*

/**
 * HTML entities, and escape routines. Source: [W3C
 * HTML named character references](http://www.w3.org/TR/html5/named-character-references.html#named-character-references).
 */
internal object Entities {
    // constants for escape options:
    const val ForText: Int = 0x1
    const val ForAttribute: Int = 0x2
    const val Normalise: Int = 0x4
    const val TrimLeading: Int = 0x8
    const val TrimTrailing: Int = 0x10

    private const val empty = -1
    private const val emptyName = ""
    private const val codepointRadix = 36
    private val codeDelims = charArrayOf(',', ';')
    private val multipoints: HashMap<String, String> =
        HashMap<String, String>() // name -> multiple character references

    private val BaseCount = 106
    private val baseSorted = ArrayList<String>(BaseCount) // names sorted longest first, for prefix matching

    /**
     * Check if the input is a known named entity
     *
     * @param name the possible entity name (e.g. "lt" or "amp")
     * @return true if a known named entity
     */
    fun isNamedEntity(name: String): Boolean {
        return extended.codepointForName(name) != empty
    }

    /**
     * Check if the input is a known named entity in the base entity set.
     *
     * @param name the possible entity name (e.g. "lt" or "amp")
     * @return true if a known named entity in the base set
     * @see .isNamedEntity
     */
    fun isBaseNamedEntity(name: String): Boolean {
        return base.codepointForName(name) != empty
    }

    fun codepointsForName(name: String, codepoints: IntArray): Int {
        val value: String? = multipoints[name]
        if (value != null) {
            codepoints[0] = value.codePointValueAt(0)
            codepoints[1] = value.codePointValueAt(1)
            return 2
        }
        val codepoint = extended.codepointForName(name)
        if (codepoint != empty) {
            codepoints[0] = codepoint
            return 1
        }
        return 0
    }

    /**
     * Finds the longest base named entity that is a prefix of the input. That is, input "notit" would return "not".
     *
     * @return longest entity name that is a prefix of the input, or "" if no entity matches
     */
    fun findPrefix(input: String): String {
        for (name in baseSorted) {
            if (input.startsWith(name)) return name
        }
        return emptyName
        // if performance critical, could consider using a Trie instead of a scan
    }

    fun escape(accum: QuietAppendable, data: String, out: OutputSettings, options: Int) {
        doEscape(data, accum, out.escapeMode(), options)
    }

    // this method does a lot, but other breakups cause rescanning and stringbuilder generations
    private fun doEscape(data: String, accum: QuietAppendable, mode: EscapeMode, options: Int) {
        val length = data.length
        var codePoint: CodePoint
        var lastWasWhite = false
        var reachedNonWhite = false
        var skipped = false
        var offset = 0
        while (offset < length) {
            codePoint = data.codePointAt(offset)

            if (options and Normalise != 0) {
                if (StringUtil.isWhitespace(codePoint.value)) {
                    if ((options and TrimLeading) != 0 && !reachedNonWhite) {
                        offset += codePoint.charCount
                        continue
                    }
                    if (lastWasWhite) {
                        offset += codePoint.charCount
                        continue
                    }
                    if (options and TrimTrailing != 0) {
                        skipped = true
                        offset += codePoint.charCount
                        continue
                    }
                    accum.append(' ')
                    lastWasWhite = true
                    offset += codePoint.charCount
                    continue
                } else {
                    lastWasWhite = false
                    reachedNonWhite = true
                    if (skipped) {
                        accum.append(' ') // wasn't the end, so need to place a normalized space
                        skipped = false
                    }
                }
            }

            appendEscaped(codePoint, accum, options, mode)
            // surrogate pairs, split implementation for efficiency on single char common case (saves creating strings, char[]):
            offset += codePoint.charCount
        }
    }

    private fun appendEscaped(
        codePoint: CodePoint,
        accum: QuietAppendable,
        options: Int,
        escapeMode: EscapeMode,
    ) {
        // specific character range for xml 1.0; drop (not encode) if so
        if (EscapeMode.xhtml == escapeMode && !isValidXmlChar(codePoint.value)) {
            return;
        }

        // surrogate pairs, split implementation for efficiency on single char common case (saves creating strings, char[]):
        val c = codePoint.value.toChar()
        if (codePoint.value < Character.MIN_SUPPLEMENTARY_CODE_POINT) {
            when {
                c == '&' -> {
                    accum.append("&amp;")
                }

                c.code == 0xA0 -> {
                    appendNbsp(accum, escapeMode)
                }

                c == '<' -> {
                    accum.append("&lt;")
                }

                c == '>' -> {
                    accum.append("&gt;")
                }

                c == '"' -> {
                    if ((options and ForAttribute) != 0) accum.append("&quot;")
                    else accum.append(c)
                }

                c == '\'' -> {
                    // special case for the Entities.escape(string) method when we are maximally escaping. Otherwise, because we output attributes in "", there's no need to escape.
                    appendApos(accum, options, escapeMode)
                }

                // we escape ascii control <x20 (other than tab, line-feed, carriage return) for XML compliance (required) and HTML ease of reading (not required) - https://www.w3.org/TR/xml/#charsets
                c.code == 0x9 || c.code == 0xA || c.code == 0xD -> {
                    accum.append(c)
                }

                else -> {
                    if (c.code < 0x20 || !canEncode(c)) {
                        appendEncoded(accum, escapeMode, codePoint.value)
                    } else {
                        accum.append(c)
                    }
                }
            }
        } else {
            if (canEncode(c)) {
                val chars = CharArray(2)
                val len = codePoint.toChars(chars, 0)
                accum.append(chars, 0, len)
            } else {
                appendEncoded(accum, escapeMode, codePoint.value)
            }
        }
    }

    private fun appendNbsp(accum: QuietAppendable, escapeMode: EscapeMode) {
        if (escapeMode != EscapeMode.xhtml) accum.append("&nbsp;")
        else accum.append("&#xa0;")
    }

    private fun appendApos(accum: QuietAppendable, options: Int, escapeMode: EscapeMode) {
        if ((options and ForAttribute) != 0 && (options and ForText) != 0) {
            if (escapeMode == EscapeMode.xhtml) accum.append("&#x27;")
            else accum.append("&apos;")
        } else {
            accum.append('\'')
        }
    }

    private fun appendEncoded(accum: QuietAppendable, escapeMode: EscapeMode, codePoint: Int) {
        val name = escapeMode.nameForCodepoint(codePoint)
        if (emptyName != name) {
            // ok for identity check
            accum.append('&').append(name).append(';')
        } else {
            accum.append("&#x")
                .append(codePoint.toHexString(HexFormat { number { removeLeadingZeros = true } }))
                .append(';')
        }
    }

    private fun canEncode(c: Char): Boolean = !c.isSurrogate()

    /**
     * https://www.w3.org/TR/2006/REC-xml-20060816/Overview.html#charsets
     * Char ::= #x9 | #xA | #xD
     *        | [#x20-#xD7FF]
     *        | [#xE000-#xFFFD]
     *        | [#x10000-#x10FFFF]
     */
    private fun isValidXmlChar(codePoint: Int): Boolean =
        codePoint == 0x9 || codePoint == 0xA || codePoint == 0xD ||
                codePoint in 0x20..0xD7FF ||
                codePoint in 0xE000..0xFFFD ||
                codePoint in 0x10000..0x10FFFF

    private fun load(e: EscapeMode, pointsData: String, size: Int) {
        e.nameKeys = arrayOfNulls(size)
        e.codeVals = IntArray(size)
        e.codeKeys = IntArray(size)
        e.nameVals = arrayOfNulls(size)
        var i = 0
        CharacterReader(pointsData).use { reader ->
            while (!reader.isEmpty()) {
                // NotNestedLessLess=10913,824;1887&
                val name: String = reader.consumeTo('=')
                reader.advance()
                val cp1: Int = reader.consumeToAny(*codeDelims).toInt(codepointRadix)
                val codeDelim: Char = reader.current()
                reader.advance()
                val cp2: Int
                if (codeDelim == ',') {
                    cp2 = reader.consumeTo(';').toInt(codepointRadix)
                    reader.advance()
                } else {
                    cp2 = empty
                }
                val indexS: String = reader.consumeTo('&')
                val index = indexS.toInt(codepointRadix)
                reader.advance()
                e.nameKeys[i] = name
                e.codeVals[i] = cp1
                e.codeKeys[index] = cp1
                e.nameVals[index] = name
                if (cp2 != empty) {
                    multipoints[name] = charArrayOf(cp1.toChar(), cp2.toChar()).concatToString()
                }
                i++
            }
            Validate.isTrue(i == size, "Unexpected count of entities loaded")
        }
    }

    enum class EscapeMode(file: String, size: Int) {
        /**
         * Restricted entities suitable for XHTML output: lt, gt, amp, and quot only.
         */
        xhtml(EntitiesData.xmlPoints, 4),

        /**
         * Default HTML output entities.
         */
        base(EntitiesData.basePoints, 106),

        /**
         * Complete HTML entities.
         */
        extended(EntitiesData.fullPoints, 2125),
        ;

        // table of named references to their codepoints. sorted so we can binary search. built by BuildEntities.
        internal lateinit var nameKeys: Array<String?>
        internal lateinit var codeVals: IntArray

        // table of codepoints to named entities.
        internal lateinit var codeKeys: IntArray
        internal lateinit var nameVals: Array<String?>

        init {
            load(this, file, size)
        }

        fun codepointForName(name: String): Int {
            val index: Int = nameKeys.binarySearch(name)
            return if (index >= 0) codeVals[index] else empty
        }

        fun nameForCodepoint(codepoint: Int): String {
            val index: Int = codeKeys.binarySearch(codepoint)
            return if (index >= 0) {
                // the results are ordered so lower case versions of same codepoint come after uppercase, and we prefer to emit lower
                // (and binary search for same item with multi results is undefined
                if (index < nameVals.size - 1 && codeKeys[index + 1] == codepoint) nameVals[index + 1]!! else nameVals[index]!!
            } else {
                emptyName
            }
        }

        companion object {
            init {
                baseSorted.addAll(base.nameKeys.mapNotNull { it })
                baseSorted.sortWith { a, b -> b.length - a.length }
            }
        }
    }
}
