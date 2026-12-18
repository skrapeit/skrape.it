package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.nodes.Entities
import it.skrape.internal.parser.text.MAX_CODE_POINT

internal class CharacterReferences(private val reader: CharacterReader, private val syntax: Syntax) {
    private val codepointHolder = IntArray(1) // holder to not have to keep creating arrays
    private val multipointHolder = IntArray(2)

    /** Returns one or two borrowed code points. A failed match leaves the input after the ampersand. */
    fun consume(additionalAllowedCharacter: Char?, inAttribute: Boolean): IntArray? {
        if (reader.isEmpty() || reader.current() == additionalAllowedCharacter ||
            reader.matchesAnySorted(notCharRefCharsSorted)
        ) return null

        reader.mark()
        return if (reader.matchConsume("#")) consumeNumericReference() else consumeNamedReference(inAttribute)
    }

    private fun consumeNumericReference(): IntArray? {
        val hex = reader.matchConsumeIgnoreCase("X")
        val digits = if (hex) reader.consumeHexSequence() else reader.consumeDigitSequence()
        if (digits.isEmpty()) {
            reader.report("absence-of-digits-in-numeric-character-reference")
            reader.rewindToMark()
            return null
        }
        finishReference()
        val value = digits.toIntOrNull(if (hex) 16 else 10) ?: -1
        reader.diagnostics?.reference(value, reader.offset)
        codepointHolder[0] = when {
            value !in 0..MAX_CODE_POINT -> Tokeniser.REPLACEMENT_CHAR.code
            syntax == Syntax.HTML && (value == 0 || value in SURROGATES) -> Tokeniser.REPLACEMENT_CHAR.code
            syntax == Syntax.HTML && value - WIN_1252_EXTENSIONS_START in win1252Extensions.indices ->
                win1252Extensions[value - WIN_1252_EXTENSIONS_START]
            else -> value
        }
        return codepointHolder
    }

    private fun consumeNamedReference(inAttribute: Boolean): IntArray? {
        val name = reader.consumeLetterThenDigitSequence()
        val terminated = reader.matches(';')
        // Only legacy names are allowed without a semicolon. Resolve complete names once.
        val count = if (terminated || Entities.isBaseNamedEntity(name)) {
            Entities.codepointsForName(name, multipointHolder)
        } else 0

        return when {
            count == 0 -> consumeLegacyPrefix(name, terminated, inAttribute)
            inAttribute && !terminated && continuesAttributeName() -> {
                reader.rewindToMark()
                null
            }
            else -> {
                finishReference()
                referenceResult(count)
            }
        }
    }

    private fun continuesAttributeName(): Boolean {
        val xmlName = syntax == Syntax.XML && reader.matchesAny('-', '_')
        return reader.matchesAsciiAlpha() || reader.matchesDigit() || reader.matches('=') || xmlName
    }

    private fun consumeLegacyPrefix(name: String, terminated: Boolean, inAttribute: Boolean): IntArray? {
        val prefix = if (inAttribute && reader.diagnostics == null) "" else Entities.findPrefix(name)
        if (terminated && name.isNotEmpty() && prefix.isEmpty()) {
            reader.report("unknown-named-character-reference")
        }
        reader.rewindToMark()
        // A shorter match leaves an alphanumeric suffix which rules it out in an attribute.
        if (inAttribute || prefix.isEmpty()) return null
        reader.matchConsume(prefix)
        finishReference()
        return referenceResult(Entities.codepointsForName(prefix, multipointHolder))
    }

    private fun finishReference() {
        reader.unmark()
        if (!reader.matchConsume(";")) reader.report("missing-semicolon-after-character-reference")
    }

    private fun referenceResult(count: Int): IntArray {
        if (count == 2) return multipointHolder
        check(count == 1)
        codepointHolder[0] = multipointHolder[0]
        return codepointHolder
    }

    private companion object {
        private val SURROGATES = 0xD800..0xDFFF
        private val notCharRefCharsSorted: CharArray =
            charArrayOf('\t', '\n', '\r', '\u000c', ' ', '<', '&').sortedArray()

        // Some illegal character escapes are parsed by browsers as windows-1252 instead. See issue #1034
        // https://html.spec.whatwg.org/multipage/parsing.html#numeric-character-reference-end-state
        const val WIN_1252_EXTENSIONS_START: Int = 0x80
        val win1252Extensions: IntArray = intArrayOf(
            // we could build this manually, but Windows-1252 is not a standard java charset so that could break on
            // some platforms - this table is verified with a test
            0x20AC, 0x0081, 0x201A, 0x0192, 0x201E, 0x2026, 0x2020, 0x2021,
            0x02C6, 0x2030, 0x0160, 0x2039, 0x0152, 0x008D, 0x017D, 0x008F,
            0x0090, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014,
            0x02DC, 0x2122, 0x0161, 0x203A, 0x0153, 0x009D, 0x017E, 0x0178,
        )
    }
}
