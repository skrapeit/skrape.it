package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Parser

internal fun Element.writeOpeningTag(accum: Appendable, out: Document.OutputSettings) {
    val tagName = safeTagName(out.syntax)
    accum.append('<').append(tagName)
    attributes?.html(accum, out)

    if (serializationTarget().childNodes.isEmpty()) {
        val xmlMode = out.syntax == Document.OutputSettings.Syntax.XML || tag.namespace != Parser.NAMESPACE_HTML
        if (xmlMode && tag.shouldSelfClose()) {
            accum.append(" />")
        } else if (!xmlMode && tag.isEmpty()) {
            accum.append('>')
        } else {
            accum.append("></").append(tagName).append('>')
        }
    } else {
        accum.append('>')
    }
}

internal fun Element.writeClosingTag(accum: Appendable, out: Document.OutputSettings) {
    if (serializationTarget().childNodes.isNotEmpty())
        accum.append("</").append(safeTagName(out.syntax)).append('>')
    // if empty, we have already closed in htmlHead
}

/* If XML syntax, normalizes < to _ in tag name. */
private fun Element.safeTagName(syntax: Document.OutputSettings.Syntax): String? {
    return if (syntax == Document.OutputSettings.Syntax.XML) Attribute.getValidKey(tagName(), syntax) else tagName()
}

internal fun Element.html(): String {
    val html = buildString { html(this) }
    return if (outputSettings.prettyPrint) html.trim { it <= ' ' } else html
}

internal fun <T : Appendable> Element.html(appendable: T): T {
    var child = serializationTarget().firstChild()
    if (child != null) {
        val printer = Printer.printerFor(child, appendable)
        while (child != null) {
            printer.traverse(child)
            child = child.nextSibling()
        }
    }
    return appendable
}

internal fun Element.isBlock(): Boolean = tag.isBlock()
