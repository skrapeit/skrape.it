package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.nodes.Printer
import it.skrape.internal.parser.nodes.TemplateContent
import it.skrape.internal.parser.nodes.serializationTarget

/**
 * A depth-first node traversor. Use to walk through all nodes under and including the specified root node, in document
 * order. The {@link NodeVisitor#head(Node, int)} and {@link NodeVisitor#tail(Node, int)} methods will be called for
 * each node.
 * <p> During traversal, structural changes to nodes are supported (e.g. {{@link Node#replaceWith(Node)},
 * {@link Node#remove()}}
 * </p>
 */
internal object NodeTraversor {
    /**
    Run a depth-first traverse of the root and all of its descendants.
    @param visitor Node visitor.
    @param root the initial node point to traverse.
    @see NodeVisitor
     */
    fun traverse(visitor: NodeVisitor, root: Node) {
        var node: Node? = root
        var depth = 0
        while (node != null) {
            val parent: Node? = node.parentNode() // remember parent to find nodes that get replaced in .head
            val origSize = parent?.childNodeSize() ?: 0
            val next: Node? = node.nextSibling()
            visitor.head(node, depth) // visit current node

            // check for modifications to the tree
            // check for modifications to the tree
            if (parent != null && !node.hasParent()) { // removed or replaced
                if (origSize == parent.childNodeSize()) { // replaced
                    node = parent.childNode(node.siblingIndex()) // replace ditches parent but keeps sibling index
                    continue
                }
                // else, removed
                node = next
                if (node == null) {
                    // was last in parent. need to walk up the tree, tail()ing on the way, until we find a suitable next. Otherwise, would revisit ancestor nodes.
                    node = parent
                    while (true) {
                        depth--
                        visitor.tail(node!!, depth)
                        if (node === root) break
                        if (node.nextSibling() != null) {
                            node = node.nextSibling()
                            break
                        }
                        node = node.parentNode()
                        if (node == null) break
                    }
                    if (node === root || node == null) break // done, break outer
                }
                continue  // don't tail removed
            }

            // Printing crosses the fragment boundary without adding a tag or nesting a recursive traversal.
            val children = if (visitor is Printer && node is Element) node.serializationTarget() else node
            if (children.childNodeSize() > 0) {
                node = children.childNode(0)
                depth++
            } else {
                while (true) {
                    if (node == null) {
                        throw Exception("as depth > 0, will have parent")
                    }
                    if (!(node.nextSibling() == null && depth > 0)) break
                    visitor.tail(node, depth) // when no more siblings, ascend
                    node = node.parentNode()
                    if (visitor is Printer && node is TemplateContent && node !== root) node = node.host
                    depth--
                }
                visitor.tail(node, depth)
                if (node == root) break
                node = node.nextSibling()
            }
        }
    }
}
