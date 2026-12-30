package it.skrape.browser.dom

import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request

private const val MAX_URLS = 32
private const val MAX_URL_BYTES = 2 * 1024

internal class ResourceSkips(urls: Set<String>) {
    // Keep the exact strings. Normalizing a supplied URL could silently widen the match.
    private val entries = buildSet {
        require(urls.size <= MAX_URLS) { "Too many resource URLs" }
        for (url in urls) {
            require(size < MAX_URLS && url.validResourceUrl()) { "Invalid resource URL" }
            add(url)
        }
    }

    fun matches(request: Request, resource: ResourceRequest?): Boolean =
        entries.isNotEmpty() && resource?.fetch?.method == "GET" &&
            matches(request.url, request.method, resource.destination)

    fun requireCompatible(recording: DomRecording) {
        if (entries.isEmpty()) return
        val conflict = recording.entries.any { matches(it.url, it.method, it.slot?.destination) }
        requireBrowser(!conflict, "DOM replay conflicts with skipped resources")
    }

    private fun matches(url: String?, method: Method?, destination: Destination?): Boolean =
        method == Method.GET && url in entries && when (destination) {
            Destination.SCRIPT, Destination.MODULE, Destination.STYLE -> true
            Destination.FETCH, null -> false
        }

    companion object {
        val NONE = ResourceSkips(emptySet())
    }
}

private fun String.validResourceUrl(): Boolean {
    if (length > MAX_URL_BYTES || encodeToByteArray().size > MAX_URL_BYTES) return false
    val authority = substringAfter("://").substringBefore('/').substringBefore('?')
    return none { it.isWhitespace() || it.isISOControl() || it in "#<>\"{}|^" } &&
        authority.validResourceAuthority() && resourceAddress(this) != null
}

// A bare closing bracket outside a character class is invalid in JavaScript Unicode mode.
private val AUTHORITY = Regex("""(?:\[([0-9a-fA-F:]+)\x5D|[^%:@\[\]]+)(?::[0-9]+)?""")
private const val IPV6_GROUPS = 8
private val IPV6_GROUP = Regex("[0-9A-Fa-f]{1,4}")

private fun String.validResourceAuthority(): Boolean {
    val match = AUTHORITY.matchEntire(this) ?: return false
    return match.groups[1]?.value?.validIpv6Literal() ?: true
}

// Ktor accepts bracketed non-addresses. Apply the same IPv6 group rules as the proxy builder.
private fun String.validIpv6Literal(): Boolean {
    val halves = split("::")
    val groups = halves.filter(String::isNotEmpty).flatMap { it.split(':') }
    val size = if (halves.size == 1) groups.size == IPV6_GROUPS else halves.size == 2 && groups.size < IPV6_GROUPS
    return size && groups.all(IPV6_GROUP::matches)
}
