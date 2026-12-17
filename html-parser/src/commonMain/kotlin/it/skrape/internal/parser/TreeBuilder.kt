package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML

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

    abstract fun defaultSettings(): ParseSettings

    open fun initialiseParse(input: String, baseUri: String, parser: Parser) {
        initialiseTree(input, baseUri, parser)
    }

    protected fun initialiseTree(input: CharSequence, baseUri: String, parser: Parser) {
        end = Token.EndTag(this)
        doc = Document(parser.defaultNamespace(), baseUri, parser)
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

    fun parse(input: String, baseUri: String, parser: Parser): Document {
        initialiseParse(input, baseUri, parser)
        runParser()
        return doc
    }

    fun parseFragment(inputFragment: String, context: Element?, baseUri: String, parser: Parser): List<Node> {
        initialiseParse(inputFragment, baseUri, parser)
        initialiseParseFragment(context)
        runParser()
        return completeParseFragment()
    }

    open fun initialiseParseFragment(context: Element?) {
        // in Html, sets up context; no-op in XML
    }

    abstract fun completeParseFragment(): List<Node>

    fun runParser() {
        try {
            val tokens = tokeniser
            do {
                val token = tokens.read()
                currentToken = token
                process(token)
                if (token is Token.StartTag && token.selfClosing) reader.diagnostics?.checkSolidus()
                // Other tokens reset on creation. Text can span multiple reads.
                if (token is Token.Character) token.reset()
            } while (token !is Token.EOF)

            // Closing a select may still populate selectedcontent. XML also unwinds namespaces.
            while (openElements.isNotEmpty()) pop()
        } finally {
            completeParse()
        }
    }

    abstract fun process(token: Token): Boolean

    // A synthetic tag can trigger another insertion before the first one has been processed.
    fun processStartTag(name: String): Boolean {
        val token = if (currentToken === start) Token.StartTag(this) else start.reset()
        return process(token.name(name))
    }

    fun processEndTag(name: String): Boolean {
        val token = if (currentToken === end) Token.EndTag(this) else end.reset()
        return process(token.name(name))
    }

    open fun pop(): Element = openElements.removeAt(openElements.lastIndex)

    fun push(element: Element) {
        openElements.add(element)
    }

    fun currentElement(): Element = openElements.lastOrNull() ?: doc

    fun currentElementIs(name: String?, namespace: String = NAMESPACE_HTML): Boolean =
        openElements.lastOrNull()?.elementIs(name, namespace) == true

    fun tagFor(tagName: String, normalName: String, namespace: String, settings: ParseSettings): Tag {
        return tagSet.valueOf(tagName, normalName, namespace, settings.preserveTagCase)
    }

    fun tagFor(token: Token.Tag): Tag {
        return tagSet.valueOf(token.name(), token.retrieveNormalName(), defaultNamespace(), settings.preserveTagCase)
    }

    /**
     * Gets the default namespace for this TreeBuilder
     * @return the default namespace
     */
    open fun defaultNamespace(): String {
        return NAMESPACE_HTML
    }

    open fun defaultTagSet(): TagSet {
        return TagSet.html()
    }
}
