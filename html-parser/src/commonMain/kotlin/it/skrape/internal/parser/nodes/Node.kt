package it.skrape.internal.parser.nodes

/** Every node has one parent at most. Only elements own a child list. */
internal abstract class Node {
    var parentRef: Element? = null
    var indexInParent: Int = 0

    abstract fun nodeName(): String
    open fun normalName(): String = nodeName()
    abstract fun nodeValue(): String
    abstract val baseUri: String
    open fun childNodeSize(): Int = 0
    open fun childNode(index: Int): Node = throw IndexOutOfBoundsException("No child at $index")

    open val outputSettings: Document.OutputSettings
        get() = ownerDocument()?.outputSettings ?: Document.OutputSettings.HTML

    open fun outerHtml(): String = buildString { Printer.printerFor(this@Node, this).traverse(this@Node) }
    abstract fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings)
    abstract fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings)

    override fun toString(): String = outerHtml()
}

internal fun Node.nameIs(normalName: String?): Boolean = normalName() == normalName
internal fun Node.parentNameIs(normalName: String): Boolean = parentRef?.nameIs(normalName) == true
internal fun Node.parent(): Element? = parentRef

internal fun Node.ownerDocument(): Document? {
    var node = this
    while (true) node = node.parentRef ?: break
    return node as? Document
}

/** Snapshot used when moving children between parents during tree construction. */
internal fun Node.childNodes(): List<Node> = List(childNodeSize(), ::childNode)

internal fun Node.remove() {
    val parent = parentRef ?: return
    parent.ensureChildNodes().removeAt(siblingIndex())
    parentRef = null
}

internal fun Node.before(node: Node) {
    val parent = parentRef ?: return
    if (node !== this) {
        node.remove()
        parent.ensureChildNodes().insertBefore(siblingIndex(), node)
        node.parentRef = parent
    }
}
