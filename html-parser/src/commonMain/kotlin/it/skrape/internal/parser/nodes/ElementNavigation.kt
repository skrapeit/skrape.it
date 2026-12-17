package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.select.Elements

internal fun Element.tagName(): String = tag.tagName
internal fun Element.elementIs(normalName: String?, namespace: String): Boolean =
    tag.normalName == normalName && tag.namespace == namespace

internal fun Element.childrenSize(): Int = if (childNodeSize() == 0) 0 else childNodes.count { it is Element }
internal fun Element.children(): Elements = childNodes.filterIsInstanceTo(Elements())
internal fun Element.appendElement(tagName: String, namespace: String = tag.namespace): Element {
    val parser = ownerDocument()?.parser() ?: Parser.htmlParser()
    val child = Element(parser.tagSet().valueOf(tagName, namespace, parser.settings()), baseUri)
    appendChild(child)
    return child
}

internal fun Element.parents(): Elements {
    val parents = Elements()
    var parent = parent()
    while (parent != null && !parent.nameIs("#root")) {
        parents.add(parent)
        parent = parent.parent()
    }
    return parents
}

internal fun Element.siblingElements(): Elements {
    val siblings = Elements()
    val parent = parentRef ?: return siblings
    for (child in parent.childNodes) if (child is Element && child !== this) siblings.add(child)
    return siblings
}

internal fun Element.elementSiblingIndex(): Int {
    val parent = parentRef ?: return 0
    return (0 until siblingIndex()).count { parent.childNode(it) is Element }
}

internal fun Element.firstElementChild(): Element? {
    val size = childNodes.size
    for (i in 0..<size) {
        val node: Node = childNodes[i]
        if (node is Element) return node
    }
    return null
}

internal fun Element.lastElementChild(): Element? {
    for (i in childNodes.indices.reversed()) {
        val node: Node = childNodes[i]
        if (node is Element) return node
    }
    return null
}
