package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal abstract class TreeBuilder {
    lateinit var parser: Parser
        internal set
    lateinit var reader: CharacterReader
        private set
    private var activeTokeniser: Tokeniser? = null
    val tokeniser: Tokeniser get() = checkNotNull(activeTokeniser) { "No parse in progress" }

    lateinit var doc: Document // current doc we are building into
        private set

    val openElements = ArrayList<Element>(32)
    open lateinit var baseUri: String // current base uri, for creating new elements
        protected set
    lateinit var currentToken: Token
    lateinit var settings: ParseSettings
        private set
    lateinit var tagSet: TagSet // the tags we're using in this parse
        private set

    private lateinit var start: Token.StartTag // start tag to process
    private lateinit var end: Token.EndTag

    abstract val defaultSettings: ParseSettings

    open fun initialiseParse(input: String, baseUri: String, parser: Parser) {
        initialiseTree(input, baseUri, parser)
    }

    protected fun initialiseTree(input: CharSequence, baseUri: String, parser: Parser) {
        end = Token.EndTag(this)
        doc = Document(parser.defaultNamespace, baseUri, parser)
        this.parser = parser
        settings = parser.settings()
        reader = CharacterReader(input)

        activeTokeniser = Tokeniser(this)
        openElements.clear()
        tagSet = parser.newTagSet()
        start = Token.StartTag(this)
        currentToken = start // init current token to the virtual start token.
        this.baseUri = baseUri
    }

    open fun completeParse() {
        // tidy up - as the Parser and Treebuilder are retained in document for settings / fragments
        if (!::reader.isInitialized) return
        reader.close()
        activeTokeniser = null
        openElements.clear()
        openElements.trimToSize()
    }

    open fun initialiseParseFragment(context: Element?) {
        // in Html, sets up context; no-op in XML
    }

    abstract fun completeParseFragment(): List<Node>

    abstract fun process(token: Token): Boolean

    // A synthetic tag can trigger another insertion before the first one has been processed.
    fun processStartTag(name: String): Boolean {
        val token = if (currentToken === start) Token.StartTag(this) else start.reset()
        return process(token.rename(name))
    }

    fun processEndTag(name: String): Boolean {
        val token = if (currentToken === end) Token.EndTag(this) else end.reset()
        return process(token.rename(name))
    }

    open fun pop(): Element = openElements.removeAt(openElements.lastIndex)

    open val defaultNamespace: String get() = NAMESPACE_HTML
    open val defaultTagSet: TagSet get() = TagSet.html()
}
