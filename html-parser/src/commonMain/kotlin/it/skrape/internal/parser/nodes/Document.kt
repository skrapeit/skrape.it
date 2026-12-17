package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag
import it.skrape.internal.parser.select.Evaluator
import it.skrape.internal.parser.util.StringUtil

internal class Document(
    namespace: String,
    location: String?,
    private val parser: Parser = Parser.htmlParser(),
) : Element(Tag("#root", namespace), location) {
    override val outputSettings = if (namespace == Parser.NAMESPACE_XML) OutputSettings.XML else OutputSettings.HTML
    var quirksMode = QuirksMode.NO_QUIRKS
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

    private fun Element.childNamed(name: String): Element? =
        childNodes.firstOrNull { it is Element && it.nameIs(name) } as? Element

    fun body(): Element {
        val html = childNamed("html") ?: appendElement("html")
        return html.childNodes.firstOrNull { it is Element && (it.nameIs("body") || it.nameIs("frameset")) }
            as? Element ?: html.appendElement("body")
    }

    // Reading a title must never create missing HTML elements in an XML document.
    fun title(): String {
        val title = childNamed("html")?.childNamed("head")?.selectFirst(titleEval) ?: return ""
        return StringUtil.normaliseWhitespace(title.text()).trim()
    }

    override fun outerHtml(): String = super.html()
    override fun nodeName(): String = "#document"
    fun parser(): Parser = parser

    enum class OutputSettings(val syntax: Syntax, val prettyPrint: Boolean) {
        HTML(Syntax.HTML, prettyPrint = true),
        XML(Syntax.XML, prettyPrint = false);

        enum class Syntax { HTML, XML }
    }

    enum class QuirksMode { NO_QUIRKS, QUIRKS, LIMITED_QUIRKS }

    private companion object {
        val titleEval = Evaluator.Tag("title")
    }
}
