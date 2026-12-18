package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.removeLastFormattingElement(): Element? = formattingElements.removeLastOrNull()

// active formatting elements
internal fun HtmlTreeBuilder.pushActiveFormattingElements(entry: Element) {
    host?.remember(entry)
    checkActiveFormattingElements(entry)
    formattingElements.add(entry)
}

internal fun HtmlTreeBuilder.checkActiveFormattingElements(entry: Element) {
    var numSeen = 0
    val size: Int = formattingElements.size - 1
    for (pos in size downTo 0) {
        val el: Element = formattingElements[pos] ?: break // marker
        // Bound pathological lists of distinct formatting tags without silently ignoring older entries.
        require(--formattingWork >= 0) { "Active formatting exceeded the document work budget" }
        if (isSameFormattingElement(entry, el)) numSeen++
        if (numSeen == MAX_IDENTICAL_FORMATTING) {
            formattingElements.removeAt(pos)
            return
        }
    }
}

internal fun HtmlTreeBuilder.originalAttributes(element: Element): Attributes? =
    host?.attributes?.get(element) ?: element.attributes

private fun HtmlTreeBuilder.isSameFormattingElement(a: Element, b: Element): Boolean =
    a.normalName() == b.normalName() && a.tag.namespace == b.tag.namespace &&
        if (host == null) a.attributes() == b.attributes() else originalAttributes(a) == originalAttributes(b)

internal fun HtmlTreeBuilder.clearFormattingElementsToLastMarker() {
    while (!formattingElements.isEmpty()) {
        removeLastFormattingElement() ?: break
    }
}

internal fun HtmlTreeBuilder.removeFromActiveFormattingElements(el: Element) {
    for (pos in formattingElements.indices.reversed()) {
        val next: Element? = formattingElements[pos]
        if (next === el) {
            formattingElements.removeAt(pos)
            return
        }
    }
}

internal fun HtmlTreeBuilder.isInActiveFormattingElements(el: Element): Boolean =
    formattingElements.indexOfLast { it === el } >= 0

internal fun HtmlTreeBuilder.getActiveFormattingElement(nodeName: String?): Element? {
    for (pos in formattingElements.indices.reversed()) {
        val next: Element? = formattingElements[pos]
        if (next == null) {
            // scope marker
            break
        } else if (next.nameIs(nodeName)) {
            return next
        }
    }
    return null
}

internal fun HtmlTreeBuilder.insertMarkerToFormattingElements() {
    formattingElements.add(null)
}

private const val MAX_IDENTICAL_FORMATTING = 3
