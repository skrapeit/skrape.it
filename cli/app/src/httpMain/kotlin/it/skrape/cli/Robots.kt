package it.skrape.cli

/** A conservative robots.txt reader. Reject ambiguous or unsupported access rules. */
internal class Robots(private val text: String) {
    fun allows(path: String): Boolean {
        if (text.isEmpty()) return true
        if (text.length > 512 * 1024 || '\uFFFD' in text) return false
        var applies = false
        var inRules = false
        for (line in text.removePrefix("\uFEFF").lineSequence()) {
            val field = line.substringBefore('#').trim()
            if (field.isEmpty()) continue
            if (':' !in field) return false
            val value = field.substringAfter(':').trim()
            when (val directive = field.substringBefore(':').trim().lowercase()) {
                "user-agent" -> {
                    if (inRules) applies = false
                    inRules = false
                    if (value == "*" || value.equals("SkrapeIt", true)) applies = true
                }
                "allow", "disallow", "crawl-delay", "request-rate" -> {
                    inRules = true
                    if (!applies || value.isEmpty()) continue
                    when (directive) {
                        "disallow" -> if (matches(path, value)) return false
                        "crawl-delay", "request-rate" -> return false
                    }
                }
            }
        }
        return true
    }

    private fun matches(path: String, pattern: String): Boolean {
        if (pattern.length > 2048 || '%' in pattern) return true
        // Deny the matching prefix for wildcard rules. This may deny additional pages.
        return if (pattern.endsWith('$') && '*' !in pattern) path == pattern.dropLast(1)
        else path.startsWith(pattern.substringBefore('*'))
    }
}
