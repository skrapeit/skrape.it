package it.skrape.internal.parser.nodes

import it.skrape.internal.dom.escapeCssIdentifier
import it.skrape.internal.parser.select.*

internal fun Element.select(cssQuery: String): List<Element> = Collector.collect(QueryParser.parse(cssQuery), this)
internal fun Element.selectDescendants(css: String): Sequence<Element> =
    Collector.stream(QueryParser.parse(css), this, descendantsOnly = true)

internal fun Element.selectFirst(evaluator: Evaluator): Element? = Collector.findFirst(evaluator, this)

private val classSplit = Regex("\\s+")

private fun Element.uniqueIdSelector(ownerDoc: Document?): String {
    val id = id()
    if (id.isEmpty()) return ""
    val selector = "#" + escapeCssIdentifier(id)
    return if (ownerDoc == null || ownerDoc.select(selector).singleOrNull() === this) selector else ""
}

internal fun Element.cssSelector(): String {
    val ownerDoc = ownerDocument()
    var idSel = uniqueIdSelector(ownerDoc)
    if (idSel.isNotEmpty()) return idSel

    // Stop at the nearest ancestor with a unique ID.
    val selector = StringBuilder()
    var el: Element? = this
    while (el != null && el !is Document) {
        idSel = el.uniqueIdSelector(ownerDoc)
        if (idSel.isNotEmpty()) {
            selector.insert(0, idSel)
            break // found a unique ID to use as ancestor; stop
        }
        selector.insert(0, el.cssSelectorComponent())
        el = el.parent()
    }
    return selector.toString()
}

private fun Element.cssSelectorComponent(): String {
    // Escape tagname, and translate HTML namespace ns:tag to CSS namespace syntax ns|tag
    val tagName: String = escapeCssIdentifier(tagName()).replace("\\:", "|")
    val selector = StringBuilder().append(tagName)

    val classes = className().split(classSplit).filterTo(linkedSetOf()) { it.isNotEmpty() }
        .joinToString(".", transform = ::escapeCssIdentifier)
    if (classes.isNotEmpty()) selector.append('.').append(classes)
    val parent: Element? = parent()
    if (parent == null || parent is Document) {
        // don't add Document to selector, as will always have a html node
        return selector.toString()
    }
    selector.insert(0, " > ")
    if (parent.select(selector.toString()).size > 1) {
        selector.append(":nth-child(${elementSiblingIndex() + 1})")
    }
    return selector.toString()
}

internal fun Element.id(): String = attr("id")
internal fun Element.className(): String = attr("class").trim()

internal fun Element.hasClass(className: String): Boolean {
    val classes = attributeOrNull("class").orEmpty()
    var start = 0
    for (end in 0..classes.length) {
        if (end == classes.length || classes[end].isWhitespace()) {
            if (end > start && end - start == className.length &&
                classes.regionMatches(start, className, 0, end - start, true)
            ) {
                return true
            }
            start = end + 1
        }
    }
    return false
}
