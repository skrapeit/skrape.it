package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.Tag

/** HTML template contents have a separate root, even for an empty template. */
internal class TemplateElement internal constructor(tag: Tag, attributes: Attributes?, baseUri: String) :
    Element(tag, null, attributes) {
    val content: TemplateContent = TemplateContent(this, baseUri)
}

/** A detached document fragment. As with Document, Element supplies the child storage. */
internal class TemplateContent internal constructor(public val host: TemplateElement, baseUri: String) :
    Element(Tag("#document-fragment"), baseUri) {
    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) = Unit
    override fun outerHtmlTail(accum: QuietAppendable, out: Document.OutputSettings) = Unit
}

internal fun Element.insertionTarget(): Element = if (this is TemplateElement) content else this

// A scraper may already have moved the fragment into the element for selector traversal.
internal fun Element.serializationTarget(): Element =
    if (this is TemplateElement && content.childNodeSize() > 0) content else this
