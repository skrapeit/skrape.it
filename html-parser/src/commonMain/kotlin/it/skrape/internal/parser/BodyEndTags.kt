package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilder.Companion.isSpecial
import it.skrape.internal.parser.HtmlTreeBuilderState.*
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.endInBody(tag: Token.EndTag): Boolean {
    val name = tag.normalName
    if (name.isFormattingTag()) return adoptFormatting(name)
    return when (name) {
        "template" -> process(tag, InHead)
        "li" -> inListItemScope(name) && closeItem(name)
        "body", "html" -> endDocumentElement(tag, name)
        "form" -> endForm()
        "p" -> endParagraph(tag)
        in Constants.DdDt -> inScope(name) && closeItem(name)
        in Constants.Headings -> endHeading(name)
        "br" -> {
            processStartTag("br")
            false
        }
        in Constants.InBodyEndClosers, in Constants.InBodyStartApplets -> endScopedBlock(name)
        else -> anyOtherEndTag(name)
    }
}

private fun HtmlTreeBuilder.closeItem(name: String): Boolean {
    generateImpliedEndTags(name)
    popStackToClose(name)
    return true
}

private fun HtmlTreeBuilder.endDocumentElement(tag: Token.EndTag, name: String): Boolean {
    val allowed = if (name == "html") onStack("body") else inScope("body")
    if (allowed) transition(AfterBody)
    return allowed && (name == "body" || process(tag))
}

private fun HtmlTreeBuilder.endForm(): Boolean {
    val insideTemplate = templateModeSize() > 0
    val form = formElement
    if (!insideTemplate) formElement = null
    if (!inScope("form") || !insideTemplate && form == null) return false
    generateImpliedEndTags()
    if (insideTemplate) popStackToClose("form") else removeFromStack(checkNotNull(form))
    return true
}

private fun HtmlTreeBuilder.endHeading(name: String): Boolean {
    if (!inScope(Constants.Headings)) return false
    generateImpliedEndTags(name)
    popStackToClose(Constants.Headings)
    return true
}

private fun HtmlTreeBuilder.endScopedBlock(name: String): Boolean {
    if (!inScope(name)) return false
    generateImpliedEndTags()
    popStackToClose(name)
    if (name in Constants.InBodyStartApplets) clearFormattingElementsToLastMarker()
    return true
}

internal fun HtmlTreeBuilder.anyOtherEndTag(name: String): Boolean {
    for (index in openElements.indices.reversed()) {
        val node = openElements[index]
        if (node.elementIs(name, Parser.NAMESPACE_HTML)) return closeItem(name)
        if (isSpecial(node)) break
    }
    return false
}

private fun HtmlTreeBuilder.endParagraph(tag: Token.EndTag): Boolean {
    if (inButtonScope("p")) return closeItem("p")
    processStartTag("p")
    return process(tag)
}
