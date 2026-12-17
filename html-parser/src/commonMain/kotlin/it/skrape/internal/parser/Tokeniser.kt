package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax

/** State machine and reusable tokens for one input. */
internal class Tokeniser(private val treeBuilder: TreeBuilder) {
    val reader = treeBuilder.reader
    private var state = TokeniserState.Data
    private var pending: Token? = null
    val dataBuffer = TokenData()

    val syntax = if (treeBuilder is XmlTreeBuilder) Syntax.XML else Syntax.HTML
    val references = CharacterReferences(reader, syntax)
    private val startPending = Token.StartTag(treeBuilder)
    private val endPending = Token.EndTag(treeBuilder)
    var tagPending: Token.Tag = startPending
    private val charPending = Token.Character()
    val doctypePending: Token.Doctype = Token.Doctype()
    val commentPending: Token.Comment = Token.Comment()
    val xmlDeclPending: Token.XmlDecl = Token.XmlDecl(treeBuilder) // xml decl building up
    private var lastStartTag: String? = null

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
        if (token is Token.StartTag) lastStartTag = token.name
    }

    fun emit(str: String) = charPending.append(str)

    fun emit(c: Char) = charPending.data.append(c)

    fun emit(codepoints: IntArray) {
        for (codepoint in codepoints) charPending.data.appendUnicodeScalar(codepoint)
    }

    fun transition(newState: TokeniserState) {
        this.state = newState
    }

    fun advanceTransition(newState: TokeniserState) {
        transition(newState)
        reader.advance()
    }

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

    internal fun allowsCdata(): Boolean =
        syntax == Syntax.XML ||
            (treeBuilder is HtmlTreeBuilder &&
                treeBuilder.adjustedCurrentElement().tag.namespace != Parser.NAMESPACE_HTML)

    fun isAppropriateEndTagToken(): Boolean =
        lastStartTag != null && tagPending.name.equals(lastStartTag, ignoreCase = true)

    companion object {
        const val REPLACEMENT_CHAR: Char = '\uFFFD' // replaces null character

    }
}
