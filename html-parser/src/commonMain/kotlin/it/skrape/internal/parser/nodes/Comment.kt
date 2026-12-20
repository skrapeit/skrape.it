package it.skrape.internal.parser.nodes

/**
 * A comment node.
 *
 */
internal class Comment(data: String) : LeafNode(data) {
    override fun nodeName(): String {
        return "#comment"
    }

    fun getData(): String = coreValue()

    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) {
        accum
            .append("<!--")
            .append(getData())
            .append("-->")
    }
}
