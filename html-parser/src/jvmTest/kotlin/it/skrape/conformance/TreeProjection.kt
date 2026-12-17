package it.skrape.conformance

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*

private const val MAX_DEPTH = 1024
private const val MAX_NODES = 30_000

/** WPT normalizes adjacent text nodes and sorts attributes by their UTF-16 names. */
internal class TreeProjection {
    private val lines = mutableListOf<String>()
    private var count = 0

    fun render(nodes: List<Node>): String {
        visit(nodes, 0)
        return lines.joinToString("\n")
    }

    private fun visit(nodes: List<Node>, depth: Int) {
        check(depth <= MAX_DEPTH)
        val pad = "| " + "  ".repeat(depth)
        val text = StringBuilder()
        fun flush() {
            if (text.isNotEmpty()) lines.add("$pad\"$text\"")
            text.clear()
        }
        for (node in nodes) {
            check(++count <= MAX_NODES)
            when (node) {
                is TextNode -> text.append(node.getWholeText())
                is DataNode -> text.append(node.getWholeData())
                else -> {
                    flush()
                    visitNode(node, pad, depth)
                }
            }
        }
        flush()
    }

    private fun visitNode(node: Node, pad: String, depth: Int) {
        when (node) {
            is Element -> visitElement(node, pad, depth)
            is ProcessingInstruction -> lines.add("$pad<?${node.target} ${node.data}?>")
            is Comment -> lines.add("$pad<!-- ${node.getData()} -->")
            is DocumentType -> lines.add("$pad<!DOCTYPE ${node.name()}${node.identifiers()}>")
            else -> error("Unsupported node ${node.nodeName()}")
        }
    }

    private fun visitElement(node: Element, pad: String, depth: Int) {
        if (node.hasAttr("data-skip")) return
        val prefix = when (node.tag.namespace) {
            Parser.NAMESPACE_HTML -> ""
            Parser.NAMESPACE_SVG -> "svg "
            Parser.NAMESPACE_MATHML -> "math "
            else -> error("Unknown namespace ${node.tag.namespace}")
        }
        lines.add("$pad<$prefix${node.tagName()}>")
        node.attributes?.sortedBy { it.qualifiedName() }?.forEach {
            lines.add("$pad  ${it.qualifiedName()}=\"${it.value}\"")
        }
        if (node is TemplateElement) {
            val content = node.content
            check(node.childNodeSize() == 0 && content.host === node)
            check(content.nodeName() == "#document-fragment" && content.parent() == null)
            check(content.childNodes.all { it.parent() === content })
            lines.add("${pad}  content")
            visit(content.childNodes, depth + 2)
        } else {
            visit(node.childNodes, depth + 1)
        }
    }
}

private fun Attribute.qualifiedName(): String {
    val prefix = when (namespaceUri) {
        null -> return key
        "http://www.w3.org/1999/xlink" -> "xlink"
        "http://www.w3.org/XML/1998/namespace" -> "xml"
        "http://www.w3.org/2000/xmlns/" -> "xmlns"
        else -> error("Unknown attribute namespace $namespaceUri")
    }
    check(key == "$prefix:$localName" || key == "xmlns" && prefix == "xmlns")
    return "$prefix $localName"
}

private fun DocumentType.identifiers(): String {
    if (name().isEmpty() || publicId().isEmpty() && systemId().isEmpty()) return ""
    return """ "${publicId()}" "${systemId()}""""
}
