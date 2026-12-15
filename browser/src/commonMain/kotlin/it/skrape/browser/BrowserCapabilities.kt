package it.skrape.browser

import it.skrape.fetcher.ProxyProtocol

public enum class BrowserAction { WAIT_FOR, CLICK, FILL, PRESS, JAVASCRIPT }

/** Availability on a successful render. A supported header or cookie list can still be empty. */
public enum class BrowserSupport { GUARANTEED, CONDITIONAL, UNSUPPORTED, UNKNOWN }

/** Capabilities of one rendering mode. Authentication is for HTTP proxies only. */
public data class ProxyCapabilities(
    val http: Boolean = false,
    val socks5: Boolean = false,
    val authentication: Boolean = false,
    val connectHeaders: Boolean = false,
    val profiles: Boolean = false,
    val httpsTargets: Boolean = http || socks5,
)

public class UnsupportedBrowserOption(backend: String, option: String) :
    UnsupportedOperationException("$backend does not support $option")

public data class NavigationCapabilities(
    val status: BrowserSupport,
    val headers: BrowserSupport,
    val cookies: BrowserSupport,
    val responseUrl: BrowserSupport,
) {
    public constructor(all: BrowserSupport) : this(all, all, all, all)
}

/**
 * A null [actions] set means the engine is unknown. An empty set means render only.
 * [maxWaits] limits the number of CSS waits in one request.
 */
public data class BrowserCapabilities(
    val backend: String,
    val actions: Set<BrowserAction>? = null,
    val maxWaits: Int? = null,
    val navigation: NavigationCapabilities = NavigationCapabilities(BrowserSupport.UNKNOWN),
    val proxy: ProxyCapabilities = ProxyCapabilities(),
    val requestHeaders: Boolean = false,
) {
    /** Check all requested options before provisioning a browser or loading a page. */
    public fun validate(request: BrowserRequest) {
        validate(request.steps)
        request.proxyProfile?.let { name ->
            require(request.proxyConfig == null) { "Select either a proxy or a remote profile" }
            require(PROFILE.matches(name)) { "Invalid proxy profile name" }
            supports(proxy.profiles, "remote proxy profiles")
        }
        request.proxyConfig?.let { route ->
            val http = route.protocol == ProxyProtocol.HTTP
            supports(if (http) proxy.http else proxy.socks5, "${route.protocol} proxies")
            if (route.username != null) supports(http && proxy.authentication, "proxy authentication")
            if (request.url.startsWith("https://")) supports(proxy.httpsTargets, "HTTPS via proxy")
            if (route.connectHeaders.isNotEmpty()) {
                supports(proxy.connectHeaders && request.url.startsWith("https://"), "proxy CONNECT headers")
            }
        }
        if (request.headers.isNotEmpty()) {
            supports(requestHeaders, "origin-scoped request headers")
            request.headers.forEach { (key, value) ->
                require(validHeader(key.lowercase(), value)) { "Invalid or reserved browser header" }
            }
        }
    }

    private fun supports(condition: Boolean, option: String) {
        if (!condition) throw UnsupportedBrowserOption(backend, option)
    }

    /** Reject the entire sequence before provisioning or navigating. Do not expose input values in errors. */
    public fun validate(steps: List<BrowserStep>) {
        var waits = 0
        steps.forEachIndexed { index, step ->
            if (actions != null && step.action !in actions) {
                throw UnsupportedBrowserAction(backend, index, step.action, "action is not supported")
            }
            if (step is BrowserStep.WaitFor && maxWaits != null && ++waits > maxWaits) {
                throw UnsupportedBrowserAction(backend, index, step.action, "at most $maxWaits CSS wait(s) allowed")
            }
        }
    }
}

private val PROFILE = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")
private val HEADER_NAME = Regex("""[a-z0-9!#$%&'*+.^_`|~-]+""")
private val RESERVED = setOf(
    "host", "connection", "content-length", "transfer-encoding", "upgrade", "keep-alive", "trailer", "te",
    "expect", "cookie", "cookie2", "origin", "referer", "accept-encoding", "via",
)

private fun validHeader(key: String, value: String): Boolean =
    HEADER_NAME.matches(key) && key !in RESERVED && !key.startsWith("proxy-") && !key.startsWith("sec-") &&
        value.all { it in ' '..'~' }

public val BrowserStep.action: BrowserAction
    get() = when (this) {
        is BrowserStep.WaitFor -> BrowserAction.WAIT_FOR
        is BrowserStep.Click -> BrowserAction.CLICK
        is BrowserStep.Fill -> BrowserAction.FILL
        is BrowserStep.Press -> BrowserAction.PRESS
        is BrowserStep.JavaScript -> BrowserAction.JAVASCRIPT
    }

/** [stepIndex] is zero-based. The human-readable message numbers steps from one. */
public class UnsupportedBrowserAction(
    public val backend: String,
    public val stepIndex: Int,
    public val action: BrowserAction,
    reason: String,
) : UnsupportedOperationException("$backend rejected step ${stepIndex + 1} ($action): $reason")

public class NavigationUnavailable(message: String) : IllegalStateException(message)
