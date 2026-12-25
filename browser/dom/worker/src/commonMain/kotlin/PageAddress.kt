package it.skrape.script.host

import it.skrape.internal.parser.util.URLUtil

/** Resolve against the page before the parent applies its network policy. */
internal fun resolveUrl(base: String, reference: String): String {
    val ref = reference.trim()
    val address = if (ref.isEmpty()) base.substringBefore('#') else URLUtil.resolve(base, ref)
    return if (' ' in address) address.replace(" ", "%20") else address
}

/** The parent supplies HTTP(S) addresses, never filenames. */
internal fun validatedAddress(text: String): String {
    val scheme = text.substringBefore("://", "")
    require(scheme == "https" || scheme == "http")
    val host = text.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    require(host.isNotEmpty() && '@' !in host && !host.startsWith(':'))
    require('\\' !in text && text.none { it <= ' ' })
    return text
}

private val authorityEnd = charArrayOf('/', '?', '#')

/** One response for the URL constructor. URLUtil strips control characters, including the field separator. */
internal fun urlParts(base: String, reference: String): String? {
    val input = reference.trim()
    val address = URLUtil.resolve(base, input).let { if (input.isEmpty()) it.substringBefore('#') else it }
    val protocol = URLUtil.schemeOf(address)?.lowercase() ?: return null
    val network = protocol == "https:" || protocol == "http:"
    val prefix = if (address.startsWith("//", protocol.length)) "//" else ""
    val start = protocol.length + prefix.length
    val pathStart = if (prefix.isEmpty()) start else address.indexOfAny(authorityEnd, start).orEnd(address)
    val host = address.substring(start, pathStart)
    val colon = host.lastIndexOf(':').takeIf { it > host.lastIndexOf(']') } ?: host.length
    val name = host.take(colon)
    if (network && (name.isEmpty() || name.any { it in "@\\ " })) return null
    if (':' in name && !(name.startsWith('[') && name.endsWith(']'))) return null
    val hostname = if (network) name.lowercase() else name
    val port = if (colon < host.lastIndex) {
        normalizedPort(protocol, host.substring(colon + 1)) ?: return null
    } else ""
    val hash = address.indexOf('#', pathStart).orEnd(address)
    val query = address.indexOf('?', pathStart).takeIf { it in 0 until hash } ?: hash
    val path = if (network && pathStart == query) "/" else address.substring(pathStart, query)
    val parts = "$protocol\n$prefix\n$hostname\n$port\n$path\n${address.substring(query, hash)}\n${address.substring(hash)}"
    return if (network && ' ' in parts) parts.replace(" ", "%20") else parts
}

private fun normalizedPort(protocol: String, raw: String): String? {
    if (!raw.all { it in '0'..'9' }) return null
    val number = raw.toIntOrNull()?.takeIf { it <= 65535 } ?: return null
    return if (protocol == "https:" && number == 443 || protocol == "http:" && number == 80) "" else number.toString()
}

private fun Int.orEnd(address: String) = if (this < 0) address.length else this
