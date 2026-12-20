package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.onStack(el: Element): Boolean = openElements.indexOfLast { it === el } >= 0

internal fun HtmlTreeBuilder.onStack(elName: String?): Boolean = getFromStack(elName) != null

internal fun HtmlTreeBuilder.getFromStack(name: String?): Element? =
    openElements.lastOrNull { it.elementIs(name, NAMESPACE_HTML) }

internal fun HtmlTreeBuilder.removeFromStack(el: Element): Boolean {
    val index = openElements.indexOfLast { it === el }
    if (index < 0) return false
    openElements.removeAt(index)
    return true
}

private inline fun HtmlTreeBuilder.popThrough(matches: (Element) -> Boolean): Element? {
    while (openElements.isNotEmpty()) {
        val element = pop()
        if (matches(element)) return element
    }
    return null
}

internal fun HtmlTreeBuilder.popStackToClose(name: String): Element? = popThrough { it.elementIs(name, NAMESPACE_HTML) }

internal fun HtmlTreeBuilder.popStackToCloseAnyNamespace(name: String): Element? = popThrough { it.nameIs(name) }

internal fun HtmlTreeBuilder.popStackToClose(names: Array<String>) {
    popThrough { it.tag.namespace == NAMESPACE_HTML && it.normalName() in names }
}

internal fun HtmlTreeBuilder.insertOnStackAfter(after: Element, inEl: Element) {
    val index = openElements.lastIndexOf(after)
    // The reference element can disappear during adoption on malformed input.
    if (index < 0) openElements.add(inEl) else openElements.add(index + 1, inEl)
}

internal fun HtmlTreeBuilder.resetBody() {
    if (!onStack("body")) {
        openElements.add(doc.body()) // not onNodeInserted, as already seen
    }
    transition(HtmlTreeBuilderState.InBody)
}
