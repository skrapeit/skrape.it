package it.skrape.cli

import it.skrape.core.htmlDocument
import it.skrape.selects.DocElement

internal class Links(private val base: String, private val pageHasBase: Boolean) {
    fun resolve(element: DocElement, attr: String, raw: String): String? {
        val reference = raw.trim(' ')
        if (reference.isEmpty() || reference.any { it.isISOControl() }) return null
        val resolved = if (pageHasBase) {
            // Avoid letting a saved page's <base> override the caller's effective base. Use
            // the same public resolver on a single inert attribute, preserving entity text.
            val escaped = reference.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
            htmlDocument("""<a href="$escaped"></a>""", base).findSingle("a").absoluteUrl("href")
        } else {
            element.absoluteUrl(attr)
        }
        return resolved.takeIf { it.isHttpUrl() }
    }
}

// Validation only. Resolution, including query and fragment handling, belongs to the parser.
internal fun String.isHttpUrl(): Boolean {
    if (!startsWith("https://", true) && !startsWith("http://", true)) return false
    for ((index, char) in withIndex()) {
        if (char.isWhitespace() || char.isISOControl() || char in "\\<>\"{}|^") return false
        if (char == '%' && (getOrNull(index + 1)?.isHex() != true || getOrNull(index + 2)?.isHex() != true)) {
            return false
        }
    }
    val authority = substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty() || '@' in authority || '%' in authority) return false
    val host = if (authority.startsWith('[')) {
        authority.substringBefore(']') + "]"
    } else {
        authority.substringBefore(':')
    }
    if (!authority.startsWith(host)) return false
    val port = authority.removePrefix(host)
    if (port.isNotEmpty() && (!port.startsWith(':') || port.drop(1).unsignedValue() !in 0L..65535L)) return false
    return if (host.startsWith('[')) host.removeSurrounding("[", "]").isIpv6() else host.isHostName()
}

private fun String.isHostName(): Boolean {
    val labels = removeSuffix(".").split('.')
    if (all { it in '0'..'9' || it == '.' }) {
        return labels.size == 4 && labels.all { it.unsignedValue() in 0L..255L }
    }
    return length <= 254 && labels.all { label ->
        label.length in 1..63 && !label.startsWith('-') && !label.endsWith('-') &&
            label.all { it.isLetterOrDigit() || it == '-' }
    }
}

private fun String.isIpv6(): Boolean {
    val parts = split("::")
    val groups = parts.filter { it.isNotEmpty() }.flatMap { it.split(':') }
    val validCount = parts.size == 1 && groups.size == 8 || parts.size == 2 && groups.size < 8
    return validCount && groups.all { it.length in 1..4 && it.all(Char::isHex) }
}

private fun Char.isHex(): Boolean = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
