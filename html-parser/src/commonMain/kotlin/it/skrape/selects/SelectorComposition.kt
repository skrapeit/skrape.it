package it.skrape.selects

import it.skrape.internal.dom.cssBlockEnd

/** Scope every alternative, including relative ones such as `> p, > a`. */
internal fun String.descendants(child: String): String = when {
    isEmpty() -> child
    child.isBlank() -> this
    else -> {
        // Keep parent alternatives together without expanding a product of nested selector lists.
        val parent = if (',' in this) ":is($this)" else this
        child.trim().mapSelectors { "$parent $it" }
    }
}

/** Split only at CSS list boundaries. Leave validation and matching to the selector engine. */
internal fun String.mapSelectors(transform: (String) -> String): String {
    if (',' !in this) return transform(this)
    val selectors = mutableListOf<String>()
    var start = 0
    var index = 0
    var nested = 0
    while (index < length) {
        when (this[index]) {
            '\\' -> index++
            '[' -> index = cssBlockEnd(index, ']')
            '(' -> if (startsSelectorList(index)) nested++ else index = cssBlockEnd(index, ')')
            ')' -> nested--
            ',' -> if (nested == 0) {
                selectors += substring(start, index).trim()
                start = index + 1
            }
        }
        index++
    }
    selectors += substring(start).trim()
    return selectors.joinToString(", ") { if (it.isEmpty()) it else transform(it) }
}

// QueryParser parses these arguments as selectors. Other pseudo arguments are text or patterns.
private val selectorLists = listOf(":is", ":has", ":not")

private fun String.startsSelectorList(open: Int): Boolean =
    selectorLists.any { startsWith(it, open - it.length) }
