package it.skrape.internal.parser.util

/** Resolve a link against a hierarchical base, preserving its query and fragment verbatim. */
internal object URLUtil {
    private val scheme = Regex("^[A-Za-z][A-Za-z0-9+.-]*:")
    private val suffixStart = charArrayOf('?', '#')

    fun schemeOf(url: String): String? = when {
        url.startsWith("https:") -> "https:"
        url.startsWith("http:") -> "http:"
        else -> scheme.find(url)?.value
    }

    fun resolve(baseUrl: String, relUrl: String): String =
        resolveRelative(baseUrl.cleanUrl(), relUrl.cleanUrl())

    private fun String.cleanUrl(): String {
        val withoutControls = if (none { it < ' ' }) this else filter { it >= ' ' }
        return withoutControls.trim(' ')
    }

    private fun resolveRelative(base: String, relative: String): String = when {
        relative.isEmpty() -> base
        schemeOf(relative) != null -> relative
        else -> schemeOf(base)?.let { resolveWithScheme(base, it, relative) }.orEmpty()
    }

    private fun resolveWithScheme(base: String, prefix: String, relative: String): String {
        val document = base.substringBefore('#')
        val location = document.substringBefore('?')
        return when {
            relative.startsWith("//") -> prefix + relative
            relative.startsWith('#') -> document + relative
            relative.startsWith('?') -> location + relative
            else -> resolvePath(location, prefix.length, relative)
        }
    }

    private fun resolvePath(location: String, start: Int, relative: String): String {
        val hasAuthority = location.startsWith("//", start)
        val pathStart = if (hasAuthority) {
            location.indexOf('/', start + 2).takeIf { it >= 0 } ?: location.length
        } else {
            start
        }
        val origin = location.substring(0, pathStart)
        val path = location.substring(pathStart)
        val directory = when {
            relative.startsWith('/') -> ""
            hasAuthority && path.isEmpty() -> "/"
            else -> path.substring(0, path.lastIndexOf('/') + 1)
        }
        val end = relative.indexOfAny(suffixStart).takeIf { it >= 0 } ?: relative.length
        return origin + normalizePath(directory + relative.substring(0, end)) + relative.substring(end)
    }

    // Only whole dot segments are special. Empty segments between slashes are significant.
    private fun normalizePath(path: String): String {
        val segments = ArrayDeque<String>()
        val rooted = path.startsWith('/')
        for (segment in path.removePrefix("/").split('/')) {
            when (segment) {
                "." -> Unit
                ".." -> segments.removeLastOrNull()
                else -> segments.addLast(segment)
            }
        }
        if (path.endsWith("/.") || path.endsWith("/..")) segments.addLast("")
        return segments.joinToString("/", prefix = if (rooted) "/" else "")
    }
}
