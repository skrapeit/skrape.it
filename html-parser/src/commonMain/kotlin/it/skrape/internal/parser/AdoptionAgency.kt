package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilder.Companion.isSpecial
import it.skrape.internal.parser.HtmlTreeBuilderState.*
import it.skrape.internal.parser.nodes.*

// https://html.spec.whatwg.org/multipage/parsing.html#adoption-agency-algorithm
private const val OUTER_LIMIT = 8
private const val INNER_LIMIT = 3

internal fun HtmlTreeBuilder.adoptFormatting(subject: String): Boolean {
    if (currentElementIs(subject) && closeCurrentFormatting()) return true
    var result: Boolean? = null
    var attempts = 0
    while (result == null && attempts++ < OUTER_LIMIT) {
        val formatting = getActiveFormattingElement(subject)
        result = if (formatting == null) anyOtherEndTag(subject) else adoptOnce(formatting)
    }
    return result ?: true
}

private fun HtmlTreeBuilder.closeCurrentFormatting(): Boolean {
    val element = currentElement()
    if (formattingElements.lastOrNull() === element) {
        removeLastFormattingElement()
    } else if (isInActiveFormattingElements(element)) {
        return false
    }
    pop()
    return true
}

// A null result requests another pass with the replacement element.
private fun HtmlTreeBuilder.adoptOnce(formatting: Element): Boolean? {
    val start = openElements.indexOfLast { it === formatting }
    return when {
        start < 0 -> {
            removeFromActiveFormattingElements(formatting)
            true
        }
        !inScope(formatting.normalName()) -> false
        else -> {
            var end = start + 1
            while (end < openElements.size && !isSpecial(openElements[end])) end++
            if (end == openElements.size) {
                while (openElements.size > start) pop()
                removeFromActiveFormattingElements(formatting)
                true
            } else {
                reparentBlock(start, end)
                null
            }
        }
    }
}

private fun HtmlTreeBuilder.reparentBlock(start: Int, end: Int) {
    val formatting = openElements[start]
    val ancestor = openElements[start - 1]
    val block = openElements[end]
    var last = block
    var bookmarkAfter: Element? = null
    // Walking backwards keeps lower indices stable when a stack entry is removed.
    for (index in end - 1 downTo start + 1) {
        val node = openElements[index]
        val position = formattingElements.indexOfLast { it === node }
        if (position < 0 || end - index > INNER_LIMIT) {
            if (position >= 0) formattingElements.removeAt(position)
            openElements.removeAt(index)
            continue
        }
        val replacement = copyFormattingElement(node)
        formattingElements[position] = replacement
        openElements[index] = replacement
        if (last === block) bookmarkAfter = replacement
        replacement.appendChild(last)
        last = replacement
    }
    insertNode(last, ancestor)
    val adopted = copyFormattingElement(formatting)
    for (child in block.childNodes()) adopted.appendChild(child)
    block.appendChild(adopted)
    // Earlier removals can shift the bookmark. Resolve its index only after walking the stack.
    if (bookmarkAfter == null) {
        formattingElements[formattingElements.indexOfLast { it === formatting }] = adopted
    } else {
        removeFromActiveFormattingElements(formatting)
        formattingElements.add(formattingElements.indexOfLast { it === bookmarkAfter } + 1, adopted)
    }
    openElements.removeAt(start)
    insertOnStackAfter(block, adopted)
}
