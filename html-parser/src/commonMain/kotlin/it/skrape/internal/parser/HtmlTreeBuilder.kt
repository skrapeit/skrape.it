package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilderState.ForeignContent
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

/**
 * HTML Tree Builder; creates a DOM from Tokens.
 */
internal class HtmlTreeBuilder : TreeBuilder() {
    var state = HtmlTreeBuilderState.Initial
    internal var originalState: HtmlTreeBuilderState? = null
    private var baseUriSetFromDoc = false
    var headElement: Element? = null
    var formElement: FormElement? = null

    // The context guides parsing but is never part of the stack or changed by the parser.
    internal var contextElement: Element? = null
    private var fragmentRoot: Element? = null

    internal val formattingElements = ArrayList<Element?>() // null marks a scope boundary
    internal val templateModes = ArrayList<HtmlTreeBuilderState>()
    internal val pendingTableCharacters = ArrayList<Token.Character>()
    internal val emptyEnd = Token.EndTag(this)
    var framesetOk = true
    var isFosterInserts: Boolean = false // if next inserts should be fostered
    var isFragmentParsing: Boolean = false // if parsing a fragment of html
        private set

    override val defaultSettings = ParseSettings.htmlDefault

    override fun initialiseParse(input: String, baseUri: String, parser: Parser) {
        // Normalize literal line breaks before tokenization. A later &#13; must remain CR.
        val html = normalizeLineBreaks(input)
        host = parser.scriptHandler?.takeIf { parser.scriptingEnabled }?.let {
            require(parser.errorLimit == 0) { "Script insertion changes source positions" }
            ScriptHost(it, parser.externalScripts)
        }
        initialiseTree(html, baseUri, parser)
        reader.diagnostics = parser.beginDiagnostics(html)

        // A reused parser must not reconstruct formatting from a previous document or fragment.
        formattingElements.clear()
        hasSelectedContent = false
        copyBudget = html.length
        formattingWork = MIN_FORMATTING_WORK + WORK_PER_CHARACTER * html.length
        skipInitialLf = false
        state = HtmlTreeBuilderState.Initial
        originalState = null
        baseUriSetFromDoc = false
        headElement = null
        formElement = null
        contextElement = null
        fragmentRoot = null
        templateModes.clear()
        pendingTableCharacters.clear()
        framesetOk = true
        isFosterInserts = false
        isFragmentParsing = false
    }

    override fun initialiseParseFragment(context: Element?) {
        // context may be null
        state = HtmlTreeBuilderState.Initial
        isFragmentParsing = true

        if (context != null) {
            contextElement = context
            context.ownerDocument()?.let { doc.quirksMode = it.quirksMode }
            if (context.tag.namespace == NAMESPACE_HTML) {
                val name = context.normalName()
                tokeniser.transition(fragmentState(name, parser.scriptingEnabled))
                if (name == "template") pushTemplateMode(HtmlTreeBuilderState.InTemplate)
            }

            // Only a synthetic html element is in scope. Closing tags cannot pop the context.
            val root = Element(tagFor("html", "html", NAMESPACE_HTML, settings), baseUri)
            fragmentRoot = root
            doc.appendChild(root)
            push(root)
            resetInsertionMode()

            formElement = generateSequence(context) { it.parent() }.filterIsInstance<FormElement>().firstOrNull()
        }
    }

    override fun completeParseFragment(): List<Node> {
        val root = fragmentRoot ?: doc
        fragmentRoot = null
        contextElement = null
        formElement = null
        return root.childNodes()
    }

    internal var host: ScriptHost? = null

    override fun completeParse() {
        host = null
        super.completeParse()
    }

    internal var hasSelectedContent = false
    internal var copyBudget = 0
    internal var formattingWork = 0L

    override fun pop(): Element {
        val element = super.pop()
        if (hasSelectedContent && element.elementIs("select", NAMESPACE_HTML)) {
            copyBudget = element.populateSelectedContent(doc, copyBudget)
        }
        return element
    }

    internal var skipInitialLf = false

    override fun process(token: Token): Boolean {
        if (skipLeadingLineFeed(token)) return true
        val pendingText = state == HtmlTreeBuilderState.Text || state == HtmlTreeBuilderState.InTableText
        if (token is Token.EOF && templateModeSize() > 0 && !pendingText) finishTemplates()
        return if (token is Token.ProcessingInstruction) {
            insertMetadata(ProcessingInstruction(token.target, token.data))
            true
        } else {
            val dispatch = if (useCurrentOrForeignInsert(token)) state else ForeignContent
            dispatch.process(token, this)
        }
    }

    fun insertHeadMetadata(tag: Token.StartTag) {
        val element = insertEmptyElementFor(tag)
        if (templateModeSize() > 0) return
        when (element.normalName()) {
            "link" -> parser.linkHandler?.invoke(element)
            "meta" -> if (element.parent() === headElement) parser.metaHandler?.invoke(element)
            "base" -> if (element.hasAttr("href")) maybeSetBaseUri(element)
        }
    }

    private fun maybeSetBaseUri(base: Element) {
        if (baseUriSetFromDoc) return
        val href: String = base.absUrl("href")
        if (href.isNotEmpty() && parser.allowBase?.invoke(href) != false) { // ignore <base target> etc
            baseUri = href
            baseUriSetFromDoc = true
            doc.setBaseUri(href)
        }
    }

    companion object {
        private const val MIN_FORMATTING_WORK = 65536L
        private const val WORK_PER_CHARACTER = 256L
        private val TagSearchSpecial = setOf(
            "address", "applet", "area", "article", "aside", "base", "basefont", "bgsound", "blockquote", "body", "br",
            "button", "caption", "center", "col", "colgroup", "dd", "details", "dir", "div", "dl", "dt", "embed",
            "fieldset", "figcaption", "figure", "footer", "form", "frame", "frameset", "h1", "h2", "h3", "h4", "h5",
            "h6",
            "head", "header", "hgroup", "hr", "html", "iframe", "img", "input", "li", "link", "listing", "main",
            "marquee", "menu", "meta", "nav", "noembed", "noframes", "noscript", "object", "ol", "p", "param",
            "plaintext",
            "pre", "script", "search", "section", "select", "source", "style", "summary", "table", "tbody", "td",
            "template", "textarea", "tfoot", "th", "thead", "title", "tr", "track", "ul", "wbr", "xmp"
        )
        private val mathTextIntegration = setOf("mi", "mn", "mo", "ms", "mtext")
        private val specialMath = mathTextIntegration + "annotation-xml"
        private val svgIntegration = setOf("desc", "foreignobject", "title")

        fun isMathmlTextIntegration(el: Element): Boolean =
            el.tag.namespace == Parser.NAMESPACE_MATHML && el.normalName() in mathTextIntegration

        fun isHtmlIntegration(el: Element): Boolean {
            if (Parser.NAMESPACE_MATHML == el.tag.namespace && el.nameIs("annotation-xml")) {
                val encoding: String = el.attr("encoding").asciiLowercase()
                if (encoding == "text/html" || encoding == "application/xhtml+xml") return true
            }

            return el.tag.namespace == Parser.NAMESPACE_SVG && el.normalName() in svgIntegration
        }

        fun isSpecial(el: Element): Boolean = when (el.tag.namespace) {
            NAMESPACE_HTML -> el.normalName() in TagSearchSpecial
            Parser.NAMESPACE_MATHML -> el.normalName() in specialMath
            Parser.NAMESPACE_SVG -> el.normalName() in svgIntegration
            else -> false
        }
    }
}
