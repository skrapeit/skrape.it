package it.skrape.browser

import io.ktor.http.URLParserException
import io.ktor.http.Url

/** The kind of top-level navigation to observe after a click. */
public enum class BrowserNavigationKind {
    /** A new document, including the final destination of a redirect. */
    DOCUMENT,

    /** A same-document fragment navigation. */
    FRAGMENT,

    /** A same-document History API change. */
    HISTORY,
}

/**
 * Arm an observer before clicking the first CSS match for [click] once. Match [url] exactly,
 * including the query. Use an absolute HTTP(S) URL without credentials. A timeout does not
 * undo the click. Follow with a condition to wait for any resulting page updates.
 */
public sealed class BrowserObservation(
    public val click: String,
    public val url: String,
    public val capability: String,
) : BrowserOperation {
    init {
        require(click.isNotBlank() && click.length <= MAX_SELECTOR) { "Invalid observation selector length" }
        require(url.isObservationUrl()) { "Expected an absolute HTTP(S) observation URL without credentials" }
    }

    /** Match a top-level navigation of the specified [kind], by default a new document. */
    public class Navigation(
        click: String,
        url: String,
        public val kind: BrowserNavigationKind = BrowserNavigationKind.DOCUMENT,
    ) : BrowserObservation(click, url, "observe.navigation@1")

    /** Match a new response by fragment-free URL, case-sensitive HTTP [method] and [status] in 200..599. */
    public class Response(
        click: String,
        url: String,
        public val method: String = "GET",
        public val status: Int = 200,
    ) : BrowserObservation(click, url, "observe.response@1") {
        init {
            require('#' !in url) { "Response URLs cannot contain fragments" }
            require(HTTP_METHOD.matches(method)) { "Invalid response method" }
            require(status in FINAL_STATUS) { "Invalid response status" }
        }
    }
}

/** Each observer requires its own [supportedObservations] entry and explicit click support. */
public interface BrowserObservationExecutor : BrowserPlanExecutor {
    /** Exact identifiers `observe.navigation@1` and/or `observe.response@1` supported by this mode. */
    public val supportedObservations: Set<String>
}

private val HTTP_METHOD = Regex("""[A-Za-z0-9!#$%&'*+.^_`|~-]+""")
private val FINAL_STATUS = 200..599
// A bare closing bracket outside a character class is invalid in JavaScript Unicode mode.
private val AUTHORITY = Regex("""(?:\[([0-9a-fA-F:]+)\x5D|[^%:@\[\]]+)(?::[0-9]+)?""")
private const val IPV6_GROUPS = 8
private val IPV6_GROUP = Regex("[0-9A-Fa-f]{1,4}")

private fun String.validAuthority(): Boolean {
    val match = AUTHORITY.matchEntire(this) ?: return false
    return match.groups[1]?.value?.let(::validIpv6) ?: true
}

// Ktor accepts bracketed non-addresses. Apply the same IPv6 group rules as the proxy builder.
private fun validIpv6(host: String): Boolean {
    val halves = host.split("::")
    val groups = halves.filter(String::isNotEmpty).flatMap { it.split(':') }
    val size = if (halves.size == 1) groups.size == IPV6_GROUPS else halves.size == 2 && groups.size < IPV6_GROUPS
    return size && groups.all(IPV6_GROUP::matches)
}

private fun String.isObservationUrl(): Boolean {
    val http = startsWith("https://", true) || startsWith("http://", true)
    val authority = substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
    val invalidCharacter = any { it.isWhitespace() || it.isISOControl() || it in "\\<>\"{}|^" }
    if (!http || !authority.validAuthority() || invalidCharacter) return false
    // Ktor can include the complete input in parse errors. Keep the original URL for exact matching only.
    return try {
        Url(this).host.isNotEmpty()
    } catch (_: URLParserException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
