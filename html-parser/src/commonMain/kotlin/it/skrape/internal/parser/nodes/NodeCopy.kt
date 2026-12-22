package it.skrape.internal.parser.nodes

private data class CopyFrame(val from: Element, val to: Element)

/** Returning null skips a subtree. Template contents may already have moved to their host in a scraper. */
internal fun Element.copyChildrenTo(
    target: Element,
    childrenOf: (Element) -> Element,
    copy: (Node) -> Node?,
) {
    val stack = ArrayDeque<CopyFrame>()
    stack.addLast(CopyFrame(childrenOf(this), target.insertionTarget()))
    while (stack.isNotEmpty()) {
        val (from, to) = stack.removeLast()
        for (i in 0 until from.childNodeSize()) {
            val child = from.childNode(i)
            val clone = copy(child) ?: continue
            to.appendChild(clone)
            if (child is Element && clone is Element) {
                val source = childrenOf(child)
                if (source.childNodeSize() > 0) stack.addLast(CopyFrame(source, clone.insertionTarget()))
            }
        }
    }
}
