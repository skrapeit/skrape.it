package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Document
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.nodes.TagSet

/** HTML or XML parser. Reuse sequentially only. Each parse resets its tree and diagnostics. */
internal class Parser(private val treeBuilder: TreeBuilder) {
    private val settings = treeBuilder.defaultSettings
    private var tagSet: TagSet? = null

    /** Treat HTML noscript as raw text when enabled. No scripts are fetched or executed. */
    var scriptingEnabled: Boolean = false

    /** Optional policy hooks for an embedded browser. */
    var linkHandler: ((Element) -> Unit)? = null
    var metaHandler: ((Element) -> Unit)? = null
    var allowBase: ((String) -> Boolean)? = null

    /** Optional synchronous host for trusted fixtures. A returned string resumes parsing at the insertion point. */
    var scriptHandler: ((Document, Element) -> String?)? = null

    /** Allow an explicit host to supply external script bodies. Never enables I/O in the parser. */
    var externalScripts: Boolean = false

    /** Upper bound per parse for HTML diagnostics. Zero disables collection. */
    var errorLimit: Int = 0
        set(value) {
            require(value >= 0)
            field = value
        }

    /** Tokenization errors and unacknowledged solidus errors from the most recent HTML parse. */
    var errors: List<HtmlParseError> = emptyList()
        private set

    internal fun newTagSet(): TagSet = treeBuilder.defaultTagSet.also { tagSet = it }

    internal fun beginDiagnostics(input: CharSequence): HtmlDiagnostics? {
        if (errorLimit == 0) {
            errors = emptyList()
            return null
        }
        val sink = mutableListOf<HtmlParseError>()
        errors = sink
        return HtmlDiagnostics(input, errorLimit, sink)
    }

    fun parseInput(input: String, baseUri: String): Document = treeBuilder.parse(input, baseUri, this)

    fun parseFragmentInput(fragment: String, context: Element?, baseUri: String): List<Node> =
        treeBuilder.parseFragment(fragment, context, baseUri, this)

    fun settings(): ParseSettings = settings

    fun tagSet(): TagSet = tagSet ?: newTagSet()

    val defaultNamespace: String get() = treeBuilder.defaultNamespace

    companion object {
        const val NAMESPACE_HTML: String = "http://www.w3.org/1999/xhtml"
        const val NAMESPACE_XML: String = "http://www.w3.org/XML/1998/namespace"
        const val NAMESPACE_MATHML: String = "http://www.w3.org/1998/Math/MathML"
        const val NAMESPACE_SVG: String = "http://www.w3.org/2000/svg"

        fun parse(html: String, baseUri: String): Document = htmlParser().parseInput(html, baseUri)

        fun parseFragment(fragmentHtml: String, context: Element?, baseUri: String): List<Node> =
            htmlParser().parseFragmentInput(fragmentHtml, context, baseUri)

        fun htmlParser(): Parser = Parser(HtmlTreeBuilder())
        fun xmlParser(): Parser = Parser(XmlTreeBuilder())
    }
}
