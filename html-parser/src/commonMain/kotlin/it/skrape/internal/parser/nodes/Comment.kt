package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable

/**
 * A comment node.
 *
 */
internal class Comment(data: String) : LeafNode(data) {
    override fun nodeName(): String {
        return "#comment"
    }

    fun getData(): String = coreValue()

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        accum
            .append("<!--")
            .append(getData())
            .append("-->")
    }
}
