package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.StringUtil

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag

import it.skrape.internal.parser.select.Evaluator

/**
 * Create a new, empty Document, in the specified namespace.
 * @param namespace the namespace of this Document's root node.
 * @param location base URI of document
 * @see .createShell
 */

internal class Document(
    private val namespace: String,
    private val location: String?,
    private val parser: Parser = Parser.htmlParser() // default, but overridable
) : Element(Tag("#root", namespace), location) {
    private var outputSettings = OutputSettings()
    private var quirksMode = QuirksMode.NO_QUIRKS
    private var templates: MutableList<TemplateElement>? = null

    internal fun registerTemplate(host: TemplateElement) {
        val list = templates ?: mutableListOf<TemplateElement>().also { templates = it }
        list.add(host)
    }

    /**
     * skrape{it} historically exposes template descendants to normal CSS queries and text extraction.
     * Move them only after tree construction, when adopting this document for that API.
     */
    fun exposeTemplateContentsForScraping() {
        val hosts = templates ?: return
        for (host in hosts) host.takeTemplateContent(host.content)
        templates = null
    }

    /**
     * Create a new, empty Document, in the HTML namespace.
     * @param baseUri base URI of document

     * @see .Document
     */

    constructor(baseUri: String?) : this(Parser.NAMESPACE_HTML, baseUri)

    /**
     * Find the root HTML element, or create it if it doesn't exist.
     * @return the root HTML element.
     */
    private fun htmlEl(): Element {
        var el: Element? = firstElementChild()
        while (el != null) {
            if (el.nameIs("html")) return el
            el = el.nextElementSibling()
        }
        return appendElement("html")
    }

    /**
    Get this document's {@code head} element.
    <p>
    As a side effect, if this Document does not already have an HTML structure, it will be created. If you do not want
    that, use {@code #selectFirst("head")} instead.

    @return {@code head} element.
     */
    fun head(): Element {
        val html: Element = htmlEl()
        var el: Element? = html.firstElementChild()
        while (el != null) {
            if (el.nameIs("head")) return el
            el = el.nextElementSibling()
        }
        return html.prependElement("head")
    }

    /**
    Get this document's {@code <body>} or {@code <frameset>} element.
    <p>
    As a <b>side effect</b>, if this Document does not already have an HTML structure, it will be created with a {@code
    <body>} element. If you do not want that, use {@code #selectFirst("body")} instead.

    @return {@code body} element for documents with a {@code <body>}, a new {@code <body>} element if the document
    had no contents, or the outermost {@code <frameset> element} for frameset documents.
     */
    fun body(): Element {
        val html: Element = htmlEl()
        var el: Element? = html.firstElementChild()
        while (el != null) {
            if (el.nameIs("body") || el.nameIs("frameset")) return el
            el = el.nextElementSibling()
        }
        return html.appendElement("body")
    }

    /**
     * Get the string contents of the document's `title` element.
     * @return Trimmed title, or empty string if none set.
     */
    fun title(): String {
        // title is a preserve whitespace tag (for document output), but normalised here
        val titleEl: Element? = head().selectFirst(titleEval)
        return if (titleEl != null) StringUtil.normaliseWhitespace(titleEl.text()).trim() else ""
    }

    override fun outerHtml(): String {
        return super.html() // no outer wrapper tag
    }

    override fun nodeName(): String {
        return "#document"
    }

    /**
     * A Document's output settings control the form of the text() and html() methods.
     */
    data class OutputSettings(
        private var escapeMode: Entities.EscapeMode = Entities.EscapeMode.BASE,
        private var prettyPrint: Boolean = true,
        private var outline: Boolean = false,
        private var indentAmount: Int = 1,
        private var maxPaddingWidth: Int = 30,
        private var syntax: Syntax = Syntax.HTML,
    ) {
        /**
         * The output serialization syntax.
         */
        enum class Syntax { HTML, XML }

        /**
        Get the document's current entity escape mode:
        <ul>
        <li><code>xhtml</code>, the minimal named entities in XHTML / XML</li>
        <li><code>base</code>, which provides a limited set of named HTML
        entities and escapes other characters as numbered entities for maximum compatibility</li>
        <li><code>extended</code>,
        which uses the complete set of HTML named entities.</li>
        </ul>
        <p>The default escape mode is <code>base</code>.
        @return the document's current escape mode
         */
        fun escapeMode(): Entities.EscapeMode {
            return escapeMode
        }

        /**
         * Set the document's escape mode, which determines how characters are escaped when the output character set
         * does not support a given character:- using either a named or a numbered escape.
         * @param escapeMode the new escape mode to use
         * @return the document's output settings, for chaining
         */
        fun escapeMode(escapeMode: Entities.EscapeMode): OutputSettings {
            this.escapeMode = escapeMode
            return this
        }

        /**
         * Get the document's current output syntax.
         * @return current syntax
         */
        fun syntax(): Syntax {
            return syntax
        }

        /**
         * Set the document's output syntax. Either `html`, with empty tags and boolean attributes (etc), or
         * `xml`, with self-closing tags.
         *
         * When set to [xml][Document.OutputSettings.Syntax.XML], the [escapeMode][.escapeMode] is
         * automatically set to [Entities.EscapeMode.XHTML], but may be subsequently changed if desired.
         * @param syntax serialization syntax
         * @return the document's output settings, for chaining
         */
        fun syntax(syntax: Syntax): OutputSettings {
            this.syntax = syntax
            if (syntax == Syntax.XML) this.escapeMode(Entities.EscapeMode.XHTML)
            return this
        }

        /**
         * Get if pretty printing is enabled. Default is true. If disabled, the HTML output methods will not re-format
         * the output, and the output will generally look like the input.
         * @return if pretty printing is enabled.
         */
        fun prettyPrint(): Boolean {
            return prettyPrint
        }

        /**
         * Enable or disable pretty printing.
         * @param pretty new pretty print setting
         * @return this, for chaining
         */
        fun prettyPrint(pretty: Boolean): OutputSettings {
            prettyPrint = pretty
            return this
        }

        /**
         * Get if outline mode is enabled. Default is false. If enabled, the HTML output methods will consider
         * all tags as block.
         * @return if outline mode is enabled.
         */
        fun outline(): Boolean {
            return outline
        }

        /**
         * Get the current tag indent amount, used when pretty printing.
         * @return the current indent amount
         */
        fun indentAmount(): Int {
            return indentAmount
        }

        /**
         * Get the current max padding amount, used when pretty printing
         * so very deeply nested nodes don't get insane padding amounts.
         * @return the current indent amount
         */
        fun maxPaddingWidth(): Int {
            return maxPaddingWidth
        }
    }

    /**
     * Get the document's current output settings.
     * @return the document's current output settings.
     */
    fun outputSettings(): OutputSettings {
        return outputSettings
    }

    enum class QuirksMode {
        NO_QUIRKS,
        QUIRKS,
        LIMITED_QUIRKS,
    }

    fun quirksMode(): QuirksMode {
        return quirksMode
    }

    fun quirksMode(quirksMode: QuirksMode): Document {
        this.quirksMode = quirksMode
        return this
    }

    /**
     * Get the parser that was used to parse this document.
     * @return the parser
     */
    fun parser(): Parser {
        return parser
    }

    companion object {
        private val titleEval: Evaluator = Evaluator.Tag("title")
    }
}
