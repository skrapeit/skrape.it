package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable

/** A processing instruction parsed in HTML, distinct from both a comment and an XML declaration. */
internal class ProcessingInstruction(val target: String, val data: String) : LeafNode(data) {
    override fun nodeName(): String = target

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        accum.append("<?").append(target)
        if (data.isNotEmpty()) accum.append(" ").append(data)
        accum.append("?>")
    }
}
