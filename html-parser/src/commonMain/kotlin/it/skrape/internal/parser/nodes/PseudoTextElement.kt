package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Tag

/**
 * Represents a [TextNode] as an [Element], to enable text nodes to be selected with
 * the [it.skrape.internal.parser.select.Selector] `:matchText` syntax.
 */

internal class PseudoTextElement(tag: Tag, baseUri: String?, attributes: Attributes?) :
    Element(tag, baseUri, attributes) {
    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) = Unit

    override fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings) = Unit
}
