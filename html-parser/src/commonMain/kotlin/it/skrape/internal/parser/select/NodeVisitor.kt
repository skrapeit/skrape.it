package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.nodes.Printer
import it.skrape.internal.parser.nodes.TemplateContent
import it.skrape.internal.parser.nodes.serializationTarget

/** Read-only depth-first traversal for text extraction and serialization, without recursion. */
internal fun interface NodeVisitor {
    fun head(node: Node, depth: Int)
    fun tail(node: Node, depth: Int) = Unit

    fun traverse(root: Node) {
        var node = root
        var depth = 0
        while (true) {
            head(node, depth)
            // Printing visits detached template contents directly, without a synthetic wrapper.
            val children = if (this is Printer && node is Element) node.serializationTarget() else node
            val first = children.firstChild()
            if (first != null) {
                node = first
                depth++
                continue
            }
            while (true) {
                tail(node, depth)
                if (node === root) return
                val sibling = node.nextSibling()
                if (sibling != null) {
                    node = sibling
                    break
                }
                val parent = checkNotNull(node.parentRef)
                node = if (this is Printer && parent is TemplateContent && parent !== root) parent.host else parent
                depth--
            }
        }
    }
}
