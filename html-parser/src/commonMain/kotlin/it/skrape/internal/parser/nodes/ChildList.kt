package it.skrape.internal.parser.nodes

/**
 * Append is the normal path during parsing. Foster parenting and adoption can move a child,
 * so repair the affected suffix only when a sibling index is actually requested.
 */
internal class ChildList : AbstractList<Node>() {
    private var nodes = arrayOfNulls<Node>(2)
    override var size = 0
        private set
    private var indexed = 0

    override fun get(index: Int): Node {
        if (index !in indices) throw IndexOutOfBoundsException("No child at $index")
        return checkNotNull(nodes[index])
    }

    fun append(node: Node) {
        ensureCapacity()
        nodes[size] = node
        node.indexInParent = size
        if (indexed == size) indexed++
        size++
    }

    fun insertBefore(index: Int, node: Node) {
        require(index in indices)
        ensureCapacity()
        nodes.copyInto(nodes, index + 1, index, size)
        nodes[index] = node
        indexed = minOf(indexed, index)
        size++
    }

    fun removeAt(index: Int) {
        require(index in indices)
        nodes.copyInto(nodes, index, index + 1, size)
        nodes[--size] = null
        indexed = minOf(indexed, index)
    }

    fun ensureIndices() {
        while (indexed < size) {
            get(indexed).indexInParent = indexed
            indexed++
        }
    }

    private fun ensureCapacity() {
        if (size == nodes.size) nodes = nodes.copyOf(size + size / 2)
    }
}
