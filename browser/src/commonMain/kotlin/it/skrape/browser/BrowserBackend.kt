package it.skrape.browser

import io.ktor.http.Url
import it.skrape.SkrapeException
import it.skrape.SkrapeItDsl
import it.skrape.SkrapeTimeoutException
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.Fetcher
import it.skrape.fetcher.ProxyConfig
import it.skrape.fetcher.ProxyRequest
import it.skrape.fetcher.request.HeadersBuilder
import it.skrape.fetcher.request.buildHeaders
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.toCookie
import it.skrape.fetcher.requestTimeoutMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@SkrapeItDsl
public data class BrowserRequest(
    var url: String = "",
    var steps: List<BrowserStep> = emptyList(),
    /** A positive whole-millisecond duration. See [requestTimeoutMillis]. */
    var timeout: Duration = 5.seconds,
    override var proxyConfig: ProxyConfig? = null,
    var proxyProfile: String? = null,
    var headers: Map<String, String> = emptyMap(),
) : ProxyRequest {
    /** Select a named route on the remote renderer. */
    public fun proxyProfile(name: String) {
        proxyProfile = name
    }

    /** Additional headers scoped to the initial origin. */
    public fun headers(init: HeadersBuilder.() -> Unit) {
        headers = buildHeaders(headers, init)
    }

    public fun snapshot(): BrowserRequest = copy(steps = steps.toList(), headers = headers.toMap())

    override fun toString(): String = "BrowserRequest(url=$url, timeout=$timeout, proxy=$proxyConfig)"

    public fun actions(init: BrowserActions.() -> Unit) {
        steps = steps + BrowserActions().apply(init).steps
    }
}

public enum class Key { Enter }

public sealed interface BrowserStep {
    public sealed interface Element : BrowserStep {
        public val selector: String
    }

    public data class WaitFor(override val selector: String) : Element
    public data class Fill(override val selector: String, val value: String) : Element
    public data class Click(override val selector: String) : Element
    public data class Press(val key: Key) : BrowserStep
    public data class JavaScript(val source: String) : BrowserStep
}

/** Status and headers of a document response reported by the backend. */
public data class Navigation(
    val status: Int,
    val statusText: String = "",
    val headers: List<Pair<String, String>> = emptyList(),
    val cookies: List<Cookie>? = null,
    /** Originating HTTP response URL when the backend can identify it. */
    val responseUrl: String? = null,
) {
    public fun cookiesFor(url: String): List<Cookie> {
        val host = Url(responseUrl ?: url).host
        return cookies ?: headers.filter { [name, _] -> name.equals("Set-Cookie", ignoreCase = true) }
            .mapNotNull { [_, value] -> value.toCookie(host) }
    }
}

@SkrapeItDsl
public data class BrowserSnapshot(val html: String, val url: String, val navigation: Navigation? = null)

/**
 * Renders a request and executes its action steps in order.
 *
 * Return the resulting HTML and URL. Include navigation metadata when the engine can
 * identify the corresponding HTTP response.
 */
public fun interface BrowserBackend {
    /** Inspect this mode without starting the browser. Custom backends can leave support unknown. */
    public fun capabilities(steps: List<BrowserStep> = emptyList()): BrowserCapabilities =
        BrowserCapabilities("Custom browser")

    public suspend fun render(request: BrowserRequest): BrowserSnapshot
}

/**
 * Adapt an HTTP navigation to a fetch result. For conditional or unknown support the render
 * may have side effects before [NavigationUnavailable] is thrown. Prefer [BrowserBackend.render] for HTML alone.
 */
public fun BrowserBackend.asFetcher(): Fetcher<BrowserRequest> =
    object : Fetcher<BrowserRequest> {
        override val requestBuilder: BrowserRequest get() = BrowserRequest()

        override suspend fun fetch(request: BrowserRequest): SkrapeResponse {
            val input = request.snapshot()
            val mode = capabilities(input.steps)
            mode.validate(input)
            if (mode.navigation.status == BrowserSupport.UNSUPPORTED) {
                throw NavigationUnavailable("${mode.backend} cannot report HTTP status for these steps. Use render().")
            }
            val requestedUrl = input.url
            val (html, url, navigation) = render(input)
            val origin = navigation?.responseUrl ?: requestedUrl
            if (navigation == null || origin.substringBefore('#') != url.substringBefore('#')) {
                throw NavigationUnavailable("${mode.backend} returned no matching HTTP response. Use render().")
            }
            return SkrapeResponse(
                responseBody = html,
                responseStatus = SkrapeResponse.Status(navigation.status, navigation.statusText),
                contentType = navigation.headers.firstOrNull { [name, _] ->
                    name.equals("Content-Type", ignoreCase = true)
                }?.second,
                headers = navigation.headers.groupBy({ it.first.lowercase() }, { it.second }),
                baseUri = url,
                cookies = navigation.cookiesFor(url),
            )
        }
    }

public fun BrowserRequest.validate() {
    require(url.startsWith("http://") || url.startsWith("https://")) { "Expected an HTTP(S) URL" }
    requestTimeoutMillis(timeout)
}

/** A browser driver or engine failed to complete the request. */
public class BrowserFailure(message: String, cause: Throwable? = null) : SkrapeException(message, cause)

public class BrowserTimeout(message: String, cause: Throwable? = null) : SkrapeTimeoutException(message, cause)
