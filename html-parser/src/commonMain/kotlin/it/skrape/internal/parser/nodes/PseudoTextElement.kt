package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.Tag

/**
 * Represents a [TextNode] as an [Element], to enable text nodes to be selected with
 * the [it.skrape.internal.parser.select.Selector] `:matchText` syntax.
 */

internal class PseudoTextElement(tag: Tag, baseUri: String?, attributes: Attributes?) :
    Element(tag, baseUri, attributes) {
    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
    }

    override fun outerHtmlTail(accum: QuietAppendable, out: Document.OutputSettings) {
    }
}
