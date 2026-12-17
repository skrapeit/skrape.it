package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.nodes.TagSet

/** HTML or XML parser. Reuse sequentially only. Each parse resets its tree and diagnostics. */
internal class Parser(private val treeBuilder: TreeBuilder) {
    private val settings = treeBuilder.defaultSettings()
    private var tagSet: TagSet? = null

    /** Treat HTML noscript as raw text when enabled. No scripts are fetched or executed. */
    var scriptingEnabled: Boolean = false

    /** Optional synchronous host for trusted fixtures. A returned string resumes parsing at the insertion point. */
    var scriptHandler: ((Document, Element) -> String?)? = null

    /** Upper bound per parse for HTML diagnostics. Zero disables collection. */
    var errorLimit: Int = 0
        set(value) {
            require(value >= 0)
            field = value
        }

    /** Tokenization errors and unacknowledged solidus errors from the most recent HTML parse. */
    var errors: List<HtmlParseError> = emptyList()
        private set

    internal fun newTagSet(): TagSet = treeBuilder.defaultTagSet().also { tagSet = it }

    internal fun beginDiagnostics(input: CharSequence): HtmlDiagnostics? {
        if (errorLimit == 0) {
            errors = emptyList()
            return null
        }
        val sink = mutableListOf<HtmlParseError>()
        errors = sink
        return HtmlDiagnostics(input, errorLimit, sink)
    }

    fun parseInput(input: String, baseUri: String): Document {
        return treeBuilder.parse(input, baseUri, this)
    }

    fun parseFragmentInput(fragment: String, context: Element?, baseUri: String): List<Node> {
        return treeBuilder.parseFragment(fragment, context, baseUri, this)
    }

    fun settings(): ParseSettings = settings

    fun tagSet(): TagSet = tagSet ?: newTagSet()

    fun defaultNamespace(): String = treeBuilder.defaultNamespace()

    companion object {
        const val NAMESPACE_HTML: String = "http://www.w3.org/1999/xhtml"
        const val NAMESPACE_XML: String = "http://www.w3.org/XML/1998/namespace"
        const val NAMESPACE_MATHML: String = "http://www.w3.org/1998/Math/MathML"
        const val NAMESPACE_SVG: String = "http://www.w3.org/2000/svg"
        // static parse functions below

        /**
         * Parse HTML into a Document.
         *
         * @param html HTML to parse
         * @param baseUri base URI of document (i.e. original fetch location), for resolving relative URLs.
         *
         * @return parsed Document
         */
        fun parse(html: String, baseUri: String): Document {
            val treeBuilder: TreeBuilder = HtmlTreeBuilder()
            return treeBuilder.parse(input = html, baseUri = baseUri, parser = Parser(treeBuilder))
        }

        /**
         * Parse a fragment of HTML into a list of nodes. The context element, if supplied, supplies parsing context.
         *
         * @param fragmentHtml the fragment of HTML to parse
         * @param context (optional) the element that this HTML fragment is being parsed for (i.e. for inner HTML). This
         * provides stack context (for implicit element creation).
         * @param baseUri base URI of document (i.e. original fetch location), for resolving relative URLs.

         *
         * @return list of nodes parsed from the input HTML. Note that the context element, if supplied, is not modified.
         */
        fun parseFragment(
            fragmentHtml: String,
            context: Element?,
            baseUri: String,
        ): List<Node> {
            val treeBuilder = HtmlTreeBuilder()
            val parser = Parser(treeBuilder)
            return treeBuilder.parseFragment(fragmentHtml, context, baseUri, parser)
        }

        /**
         * Create a new HTML parser. This parser treats input as HTML5, and enforces the creation of a normalised document,
         * based on a knowledge of the semantics of the incoming tags.
         * @return a new HTML parser.
         */
        fun htmlParser(): Parser {
            return Parser(HtmlTreeBuilder())
        }

        /**
         * Create a new XML parser. This parser assumes no knowledge of the incoming tags and does not treat it as HTML,
         * rather creates a simple tree directly from the input.
         * @return a new simple XML parser.
         */
        fun xmlParser(): Parser {
            return Parser(XmlTreeBuilder())
        }
    }
}
