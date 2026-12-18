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
