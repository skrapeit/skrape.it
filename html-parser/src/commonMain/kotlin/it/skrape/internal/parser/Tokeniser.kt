package it.skrape.internal.parser

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.text.MAX_CODE_POINT
import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.nodes.Entities

/** State machine and reusable tokens for one input. */
internal class Tokeniser(private val treeBuilder: TreeBuilder) {
    private val reader = treeBuilder.reader
    private var state = TokeniserState.Data
    private var pending: Token? = null
    val dataBuffer = TokenData()

    val syntax = if (treeBuilder is XmlTreeBuilder) Syntax.XML else Syntax.HTML
    private val startPending = Token.StartTag(treeBuilder)
    private val endPending = Token.EndTag(treeBuilder)
    var tagPending: Token.Tag = startPending
    private val charPending = Token.Character()
    val doctypePending: Token.Doctype = Token.Doctype()
    val commentPending: Token.Comment = Token.Comment()
    val xmlDeclPending: Token.XmlDecl = Token.XmlDecl(treeBuilder) // xml decl building up
    private var lastStartTag: String? = null

    private val codepointHolder = IntArray(1) // holder to not have to keep creating arrays
    private val multipointHolder = IntArray(2)

    fun read(): Token {
        while (pending == null) {
            val current = state
            current.read(this, reader)
            reader.diagnostics?.advanceTo(reader.offset, current == TokeniserState.CdataSection)
        }

        // Text preceding a tag is returned first. Keep the tag for the next call.
        if (charPending.data.hasData()) return charPending
        return checkNotNull(pending).also { pending = null }
    }

    fun emit(token: Token) {
        check(pending == null)
        pending = token
        if (token is Token.StartTag) lastStartTag = token.name()
    }

    fun emit(str: String) = charPending.append(str)

    fun emit(c: Char) = charPending.data.append(c)

    fun emit(codepoints: IntArray) {
        for (codepoint in codepoints) charPending.data.appendCodePoint(codepoint)
    }

    fun transition(newState: TokeniserState) {
        this.state = newState
    }

    fun advanceTransition(newState: TokeniserState) {
        transition(newState)
        reader.advance()
    }

    /** Returns one or two borrowed code points. A failed match leaves the input after the ampersand. */
    fun consumeCharacterReference(additionalAllowedCharacter: Char?, inAttribute: Boolean): IntArray? {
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
            value !in 0..MAX_CODE_POINT -> REPLACEMENT_CHAR.code
            syntax == Syntax.HTML && (value == 0 || value in SURROGATES) -> REPLACEMENT_CHAR.code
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

    fun matchesTagStart(): Boolean =
        if (syntax == Syntax.XML) reader.matchesXmlNameStart() else reader.matchesAsciiAlpha()

    fun createTagPending(start: Boolean): Token.Tag {
        tagPending = if (start) startPending.reset() else endPending.reset()
        return tagPending
    }

    fun createXmlDeclPending(isDeclaration: Boolean): Token.XmlDecl {
        val decl: Token.XmlDecl = xmlDeclPending.reset()
        decl.isDeclaration = isDeclaration
        tagPending = decl
        return decl
    }

    fun emitTagPending() {
        tagPending.finaliseTag()
        if (reader.diagnostics != null && tagPending.isEndTag()) {
            if (tagPending.hasAttributes()) reader.report("end-tag-with-attributes", -1)
            if (tagPending.selfClosing) reader.report("end-tag-with-trailing-solidus", -1)
        }
        emit(tagPending)
    }

    internal fun allowsCdata(): Boolean =
        syntax == Syntax.XML ||
            (treeBuilder is HtmlTreeBuilder &&
                treeBuilder.adjustedCurrentElement().tag.namespace != Parser.NAMESPACE_HTML)

    // https://html.spec.whatwg.org/multipage/parsing.html#processing-instruction-open-state
    internal fun readProcessingInstruction() {
        reader.advance() // '?'
        transition(TokeniserState.Data)
        if (reader.isEmpty()) return reader.report("eof-in-processing-instruction")
        val target = if (reader.matchesAsciiAlpha() || reader.matches('_')) {
            reader.consumeMatching { StringUtil.isAsciiLetter(it) || StringUtil.isDigit(it) || it == '-' || it == '_' }
        } else {
            ""
        }
        if (reader.isEmpty()) return reader.report("eof-in-processing-instruction")
        val next = reader.current()
        if (target.isEmpty() || target.equals("xml", true) || target.equals("xml-stylesheet", true) ||
            (next != '?' && next != '>' && !StringUtil.isWhitespace(next.code))
        ) {
            reader.report(
                when {
                    target.isEmpty() -> "invalid-first-character-of-processing-instruction-target"
                    target.equals("xml", true) || target.equals("xml-stylesheet", true) -> "disallowed-processing-instruction-target"
                    else -> "invalid-processing-instruction-target"
                }
            )
            createBogusCommentPending()
            commentPending.append('?').append(target)
            transition(TokeniserState.BogusComment)
            return
        }
        // The PI tokenization tests locate an unfinished instruction at the end of its target.
        val targetEnd = reader.offset
        while (StringUtil.isWhitespace(reader.current().code)) reader.advance()
        val data = reader.consumeTo('>')
        if (reader.isEmpty()) return reader.report("eof-in-processing-instruction", targetEnd - reader.offset)
        reader.advance()
        emit(Token.ProcessingInstruction(target, data.removeSuffix("?")))
    }

    fun createCommentPending() {
        commentPending.reset()
    }

    fun emitCommentPending() {
        emit(commentPending)
    }

    fun createBogusCommentPending() {
        commentPending.reset()
        commentPending.bogus = true
    }

    fun createDoctypePending() {
        doctypePending.reset()
    }

    fun emitDoctypePending() {
        emit(doctypePending)
    }

    fun createTempBuffer() {
        dataBuffer.reset()
    }

    fun isAppropriateEndTagToken(): Boolean =
        lastStartTag != null && tagPending.name().equals(lastStartTag, ignoreCase = true)

    companion object {
        private val SURROGATES = 0xD800..0xDFFF
        const val REPLACEMENT_CHAR: Char = '\uFFFD' // replaces null character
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
