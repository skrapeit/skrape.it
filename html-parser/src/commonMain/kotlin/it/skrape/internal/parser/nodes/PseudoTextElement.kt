package it.skrape.internal.parser.nodes

/** A query-local view for `:matchText`. Never insert the view or its copied text into the source tree. */
internal class PseudoTextElement(source: Element, text: TextNode) :
    Element(source.tag, null, source.attributes?.clone()) {
    init {
        parentRef = source.parentRef
        indexInParent = source.siblingIndex()
        appendChild(TextNode(text.getWholeText()))
    }

    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) = Unit
    override fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings) = Unit
}
