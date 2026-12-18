package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.select.NodeVisitor

internal fun Node.firstChild(): Node? = if (childNodeSize() == 0) null else childNode(0)
internal fun Node.firstSibling(): Node = parentRef?.firstChild() ?: this

internal fun Node.siblingIndex(): Int {
    parentRef?.childList?.ensureIndices()
    return indexInParent
}

internal fun Node.nextSibling(): Node? {
    val parent = parentRef ?: return null
    val index = siblingIndex() + 1
    return if (index < parent.childNodeSize()) parent.childNode(index) else null
}

internal fun Node.previousSibling(): Node? {
    val parent = parentRef ?: return null
    val index = siblingIndex() - 1
    return if (index >= 0) parent.childNode(index) else null
}

internal fun Node.nextElementSibling(): Element? {
    var next = nextSibling()
    while (next != null && next !is Element) next = next.nextSibling()
    return next
}

internal fun Node.previousElementSibling(): Element? {
    var previous = previousSibling()
    while (previous != null && previous !is Element) previous = previous.previousSibling()
    return previous
}

internal fun Node.traverse(visitor: NodeVisitor) = visitor.traverse(this)

/** Pre-order traversal stops at this root even when it has siblings. */
internal fun Node.nodeStream(): Sequence<Node> = generateSequence(this) { node ->
    node.firstChild() ?: node.nextAfterSubtree(this)
}

private fun Node.nextAfterSubtree(root: Node): Node? {
    var node: Node? = this
    while (node != null && node !== root) {
        node.nextSibling()?.let { return it }
        node = node.parentRef
    }
    return null
}

internal fun Element.stream(): Sequence<Element> = nodeStream().filterIsInstance<Element>()
