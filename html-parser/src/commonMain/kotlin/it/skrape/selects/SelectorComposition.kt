package it.skrape.selects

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
    var depth = 0
    var quote: Char? = null
    var escaped = false
    forEachIndexed { index, char ->
        when {
            escaped -> escaped = false
            char == '\\' -> escaped = true
            quote != null -> if (char == quote) quote = null
            char == '\'' || char == '"' -> quote = char
            char in "([" -> depth++
            char in ")]" -> depth--
            char == ',' && depth == 0 -> {
                selectors += substring(start, index).trim()
                start = index + 1
            }
        }
    }
    selectors += substring(start).trim()
    return selectors.joinToString(", ") { if (it.isEmpty()) it else transform(it) }
}
