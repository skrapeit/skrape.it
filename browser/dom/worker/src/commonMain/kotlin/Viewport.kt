package it.skrape.script.host

/** The fixed CSS viewport used by layout, stylesheet selection and window.matchMedia. */
internal object Viewport {
    const val WIDTH = 1280
    const val HEIGHT = 720
    const val DEFAULT_FONT = 16.0

    private val mediaTypes = setOf("all", "screen", "print", "speech")
    private val size = Regex("""\((min|max)-(width|height):\s*([0-9]+(?:\.[0-9]+)?)(px|em|rem)\)""")
    private val conjunction = Regex("""\s+and\s+""")

    fun matches(media: String): Boolean = when {
        media.length > 4096 -> false
        media.isBlank() || media == "all" || media == "screen" -> true
        else -> media.lowercase().splitToSequence(',').any { query ->
            val condition = query.trim().removePrefix("only ").trimStart()
            val negated = condition.startsWith("not ")
            val features = condition.removePrefix("not ").trimStart()
            if (negated && features.substringBefore(' ') !in mediaTypes) return@any false
            conjunction.splitToSequence(features).all(::matchesFeature) != negated
        }
    }

    private fun matchesFeature(feature: String): Boolean = when (feature) {
        "all", "screen", "(pointer: fine)", "(prefers-color-scheme)",
        "(prefers-color-scheme: light)", "(display-mode: browser)" -> true
        else -> size.matchEntire(feature)?.let {
            val (bound, axis, amount, unit) = it.destructured
            val actual = if (axis == "width") WIDTH else HEIGHT
            val limit = amount.toDoubleOrNull()?.takeIf(Double::isFinite) ?: return@let false
            val pixels = if (unit == "px") limit else limit * DEFAULT_FONT
            if (bound == "min") actual >= pixels else actual <= pixels
        } ?: false
    }
}
