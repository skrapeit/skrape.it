package it.skrape.script.host

internal val variableReference = Regex("""var\(\s*(--[\w-]+)\s*(?:,([^()]*))?\)""")
private val customProperty = Regex("""--[\w-]+""")
private val displays = setOf("none", "block", "inline", "inline-block", "flex", "grid")
private val positions = setOf("static", "relative", "absolute", "fixed")
private val dimension = Regex("""(?:\d+|\d*\.\d+)(?:px|%|rem|vw|vh)""")

private val sizes = setOf("width", "min-width", "max-width", "height", "min-height", "max-height")
private val negativeLength = Regex("""-(?:\d+|\d*\.\d+)(?:px|%|em|rem)""")

internal fun rejectsNegativeSize(name: String, value: String): Boolean =
    value.startsWith('-') && name in sizes && negativeLength.matches(value) && value.any { it in '1'..'9' }

/** Match the declaration subset supported by the style and layout host. */
internal fun supportsCss(condition: String): Boolean {
    val declaration = condition.trim().removeSurrounding("(", ")")
    val colon = declaration.indexOf(':')
    return colon > 0 && supportsCss(declaration.take(colon).trim(), declaration.substring(colon + 1))
}

internal fun supportsCss(property: String, value: String): Boolean {
    val token = value.trim()
    if (token.isEmpty()) return false
    if (customProperty.matches(property)) return token.none { it in ";{}" }
    val variable = token.startsWith("var(") && variableReference.matches(token)
    return when (property.lowercase()) {
        "display" -> variable || token in displays
        "position" -> variable || token in positions
        "box-sizing" -> variable || token == "content-box" || token == "border-box"
        "height", "width" -> variable || token == "auto" || token == "0" || dimension.matches(token)
        "color", "background-color", "visibility", "opacity" -> variable
        else -> false
    }
}
