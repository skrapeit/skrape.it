package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*

/** Serialize the light DOM before the scraping DSL parses it with scripting disabled. */
internal fun Document.snapshotHtml(): String = buildString {
    val printer = SnapshotPrinter(this@snapshotHtml, this)
    for (node in this@snapshotHtml.childNodes) printer.traverse(node)
}

private class SnapshotPrinter(document: Document, output: Appendable) :
    Printer(document, output, Document.OutputSettings.HTML) {
    private val declarations = ShadowDeclarations()
    private var hiddenDepth: Int? = null

    override fun head(node: Node, depth: Int) {
        if (hiddenDepth != null) return
        if (node is TemplateElement && declarations.claim(node)) {
            hiddenDepth = depth
        } else {
            super.head(node, depth)
        }
    }

    override fun tail(node: Node, depth: Int) {
        if (hiddenDepth == null) super.tail(node, depth)
        if (hiddenDepth == depth) hiddenDepth = null
    }

    override fun addText(node: TextNode, textOptions: Int, depth: Int) {
        if (node.parentRef?.elementIs("noscript", Parser.NAMESPACE_HTML) == true) {
            accum.append(node.getWholeText())
        } else {
            super.addText(node, textOptions, depth)
        }
    }
}

// Use one traversal-local registry in both serialization and live box indexing.
// Ordinary templates, invalid hosts and later declarations remain in the light DOM.
internal class ShadowDeclarations {
    private val hosts = mutableSetOf<Element>()

    fun claim(template: TemplateElement): Boolean {
        val host = template.parentRef ?: return false
        if (host.tag.namespace != Parser.NAMESPACE_HTML) return false
        val name = host.normalName()
        if (name !in shadowHosts && '-' !in name) return false
        val mode = template.attr("shadowrootmode")
        return (mode.equals("open", true) || mode.equals("closed", true)) && hosts.add(host)
    }
}

private val shadowHosts = setOf(
    "article", "aside", "blockquote", "body", "div", "footer", "h1", "h2", "h3",
    "h4", "h5", "h6", "header", "main", "nav", "p", "section", "span",
)
