package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*

// Adoption and reconstruction both recreate the original start tag, including all its attributes.
internal fun HtmlTreeBuilder.copyFormattingElement(entry: Element): Element {
    val attributes = originalAttributes(entry)
    copyBudget -= 1 + (attributes?.size ?: 0)
    require(copyBudget >= 0) { "Formatting exceeded the document copy budget" }
    return Element(entry.tag, null, attributes?.clone()).also { host?.remember(it) }
}

internal fun HtmlTreeBuilder.reconstructFormattingElements() {
    var pos = formattingElements.lastIndex
    val last = formattingElements.lastOrNull() ?: return
    if (onStack(last)) return
    while (pos > 0) {
        if (formattingElements[pos - 1]?.let { onStack(it) } != false) break
        pos--
    }
    for (index in pos..formattingElements.lastIndex) {
        val entry = checkNotNull(formattingElements[index])
        val replacement = copyFormattingElement(entry)
        doInsertElement(replacement)
        formattingElements[index] = replacement
    }
}

internal fun String.isFormattingTag(): Boolean = when (this) {
    "a", "b", "big", "code", "em", "font", "i", "nobr", "s", "small", "strike", "strong", "tt", "u" -> true
    else -> false
}
