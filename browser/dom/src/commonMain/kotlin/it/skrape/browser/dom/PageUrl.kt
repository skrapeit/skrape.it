package it.skrape.browser.dom

import io.ktor.http.*
import it.skrape.browser.BrowserFailure
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.ProxyConfig

internal fun resourceAddress(value: String): Url? = try {
    address(value)
} catch (_: BrowserFailure) {
    null
} catch (_: URLParserException) {
    null
} catch (_: IllegalArgumentException) {
    null
}

internal fun address(value: String): Url {
    val authority = value.substringAfter("://", "").substringBefore('/').substringBefore('?').substringBefore('#')
    requireBrowser(
        WorkerWire.fitsUrl(value) && (value.startsWith("http://") || value.startsWith("https://")) &&
            value.none { it <= ' ' || it == '\\' } && authority.isNotEmpty() &&
            authority.none { it == '@' || it == '%' } && !authority.startsWith(':'),
        "Invalid HTTP address",
    )
    return URLBuilder(value).apply {
        if ("/." in value || "/%" in value) resolveDotSegments()
        preserveQueryOrder(value)
    }.build()
}

// Ktor joins relative redirects without removing dot segments. Apply the URL policy to
// the resolved path, preserving encoded slashes, empty segments and trailing slashes.
private fun URLBuilder.resolveDotSegments() {
    val decoded = pathSegments
    val encoded = encodedPathSegments
    encodedPathSegments = buildList {
        decoded.forEachIndexed { index, segment ->
            when (segment) {
                "." -> Unit
                // On Android, removeLast() can bind to the API 35 java.util.List method.
                ".." -> if (size > 1) removeAt(lastIndex)
                else -> add(encoded[index])
            }
        }
        if (decoded.lastOrNull() == "." || decoded.lastOrNull() == "..") add("")
    }
}

// Ktor groups values by key and drops repeated flags. Keep the encoded query intact as HttpFetcher does.
private fun URLBuilder.preserveQueryOrder(raw: String) {
    val query = raw.substringBefore('#').substringAfter('?', "")
    if ('&' !in query || query == build().encodedQuery) return
    encodedParameters.clear()
    encodedParameters.appendAll(query, emptyList())
}

internal fun Url.requireDistinctOrigin(proxy: ProxyConfig?) {
    if (proxy == null) return
    val sameHost = proxy.host.equals(host.removeSurrounding("[", "]"), ignoreCase = true)
    requireBrowser(!sameHost || proxy.port != port, "Cannot use the proxy as a page origin")
}

internal fun Url.sameOrigin(other: Url): Boolean =
    protocol == other.protocol && host.equals(other.host, true) && port == other.port

internal val Url.networkUrl: String get() = toString().substringBefore('#')

internal fun Url.pageUrl(): String {
    if (encodedPath.isNotEmpty()) return toString()
    val address = toString()
    val authority = address.substringBefore('?').substringBefore('#')
    return authority + "/" + address.removePrefix(authority)
}

private fun Url.redirect(location: String): Url {
    val keepQuery = location.isEmpty() || location.startsWith('#')
    val target = URLBuilder(this).apply {
        if (!keepQuery) {
            parameters.clear()
            trailingQuery = false
        }
        takeFrom(location)
        preserveQueryOrder(if (keepQuery) this@redirect.networkUrl else location)
    }
    return address(target.buildString())
}

internal fun Url.redirect(location: String, body: String?, access: ResourceLoad?): Url? {
    val target = redirect(location)
    val next = access?.policy?.upgrade(target) ?: target
    if (body == null || sameOrigin(next)) return next
    if (access == null) throw BrowserFailure("Cannot redirect a request body to another origin")
    return null
}
