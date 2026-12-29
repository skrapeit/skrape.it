package it.skrape.internal.parser.nodes

import it.skrape.internal.dom.DomElement

/** Most elements have zero or one child. Allocate a list on the second append or on demand. */
internal abstract class ContainerNode : Node() {
    private var onlyChild: Node? = null
    internal var childList: ChildList? = null
        private set

    val childNodes: List<Node>
        get() = childList ?: if (onlyChild == null) emptyList() else ensureChildNodes()

    override fun childNodeSize(): Int = childList?.size ?: if (onlyChild == null) 0 else 1

    override fun childNode(index: Int): Node {
        if (index == 0) onlyChild?.let { return it }
        return childNodes[index]
    }

    fun forEachChildNode(onText: (String) -> Unit, onElement: (DomElement) -> Unit) {
        repeat(childNodeSize()) { index ->
            when (val child = childNode(index)) {
                is TextNode -> onText(child.getWholeText())
                is Element -> onElement(child)
            }
        }
    }

    fun ensureChildNodes(): ChildList = childList ?: ChildList().also { list ->
        onlyChild?.let(list::append)
        onlyChild = null
        childList = list
    }

    protected fun appendDetached(child: Node) {
        if (onlyChild == null && childList == null) {
            onlyChild = child
            child.indexInParent = 0
        } else {
            ensureChildNodes().append(child)
        }
    }

    /** Transfer the storage itself when exposing a template fragment to the scraper. */
    protected fun moveChildrenTo(target: Element) {
        if (childNodeSize() == 0) return
        check(target.childNodeSize() == 0)
        val destination: ContainerNode = target
        destination.childList = childList
        destination.onlyChild = onlyChild
        onlyChild?.parentRef = target
        childList?.forEach { it.parentRef = target }
        childList = null
        onlyChild = null
    }

    fun empty() {
        onlyChild?.parentRef = null
        onlyChild = null
        childList?.forEach { it.parentRef = null }
        childList = null
    }
}
