package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable

/**
 * Create a new DataNode.
 * A data node, for contents of style, script tags etc, where contents should not show in text().
 *
 * @param data data contents
 */
internal class DataNode(data: String) : LeafNode(data) {
    override fun nodeName(): String {
        return "#data"
    }

    fun getWholeData(): String = coreValue()

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        /* For XML output, escape the DataNode in a CData section. The data may contain pseudo-CData content if it was
        parsed as HTML, so don't double up Cdata. Output in polyglot HTML / XHTML / XML format. */
        val data = getWholeData()
        if (out.syntax() === Document.OutputSettings.Syntax.xml && !data.contains("<![CDATA[")) {
            if (parentNameIs("script")) {
                accum.append("//<![CDATA[\n").append(data).append("\n//]]>")
            } else if (parentNameIs("style")) {
                accum.append("/*<![CDATA[*/\n").append(data).append("\n/*]]>*/")
            } else {
                accum.append("<![CDATA[").append(data).append("]]>")
            }
        } else {
            // In HTML, data is not escaped in the output of data nodes, so < and & in script, style is OK
            accum.append(data)
        }
    }
}
