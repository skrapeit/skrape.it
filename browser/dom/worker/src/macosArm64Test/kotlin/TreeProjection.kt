package it.skrape.script.host

import it.skrape.internal.parser.nodes.DataNode
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.nodes.TextNode

internal fun project(node: Node, prefix: String, output: MutableList<String>) {
    when (node) {
        is Element -> {
            output.add("$prefix<${node.tagName}>")
            node.attributes?.let { values ->
                for (attr in values.sortedBy { it.key }) {
                    output.add("$prefix  ${attr.key}=\"${attr.value}\"")
                }
            }
            node.childNodes.forEach { project(it, "$prefix  ", output) }
        }
        is DataNode -> output.add("$prefix\"${node.getWholeData()}\"")
        is TextNode -> output.add("$prefix\"${node.getWholeText()}\"")
        else -> error("Unexpected node")
    }
}
