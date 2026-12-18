package it.skrape.script.host

internal const val appleAvailable = false

/** The parent supplies HTTP(S) addresses, never filenames. */
internal fun validatedAddress(text: String): String {
    val scheme = text.substringBefore("://", "")
    require(scheme == "https" || scheme == "http")
    val host = text.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    require(host.isNotEmpty() && '@' !in host && !host.startsWith(':'))
    require('\\' !in text && text.none { it <= ' ' })
    return text
}

/** Resolve references in the document. The parent authorizes each resulting address. */
internal val resolver = UrlResolver { base, reference ->
    val ref = reference.trim()
    val scheme = base.substringBefore("://")
    val origin = "$scheme://" + base.substringAfter("://").substringBefore('/').substringBefore('?')
    val prefix = ref.substringBefore(':')
    when {
        ':' in ref && prefix.isNotEmpty() && prefix.first().isLetter() &&
            prefix.all { it.isLetterOrDigit() || it in "+-." } -> ref
        ref.startsWith("//") -> "$scheme:$ref"
        ref.isEmpty() || ref.startsWith('#') -> base.substringBefore('#') + ref
        ref.startsWith('?') -> base.substringBefore('#').substringBefore('?') + ref
        else -> {
            val path = base.removePrefix(origin).substringBefore('#').substringBefore('?')
            val name = ref.substringBefore('#').substringBefore('?')
            val combined = if (name.startsWith('/')) name else path.substringBeforeLast('/', "") + "/" + name
            val parts = mutableListOf<String>()
            for (piece in combined.drop(1).split('/')) {
                when (piece) {
                    "." -> Unit
                    ".." -> parts.removeLastOrNull()
                    else -> parts.add(piece)
                }
            }
            if (combined.endsWith("/..") || combined.endsWith("/.")) parts.add("")
            origin + "/" + parts.joinToString("/") + ref.drop(name.length)
        }
    }
}
