package it.skrape.browser

import io.ktor.http.Url
import it.skrape.SkrapeItDsl
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.NonBlockingFetcher
import it.skrape.fetcher.Result
import it.skrape.fetcher.toCookie

@SkrapeItDsl
public data class BrowserRequest(
    var url: String = "",
    var steps: List<BrowserStep> = emptyList(),
    var timeoutMillis: Int = 5_000,
) {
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
        return cookies ?: headers.filter { (name, _) -> name.equals("Set-Cookie", ignoreCase = true) }
            .mapNotNull { (_, value) -> value.toCookie(host) }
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
    public suspend fun render(request: BrowserRequest): BrowserSnapshot
}

public fun BrowserBackend.asFetcher(): NonBlockingFetcher<BrowserRequest> =
    object : NonBlockingFetcher<BrowserRequest> {
        override val requestBuilder: BrowserRequest get() = BrowserRequest()

        override suspend fun fetch(request: BrowserRequest): Result {
            val page = render(request)
            val navigation = checkNotNull(page.navigation) { "This browser mode only returns HTML and a URL" }
            return Result(
                responseBody = page.html,
                responseStatus = Result.Status(navigation.status, navigation.statusText),
                contentType = navigation.headers.firstOrNull { (name, _) ->
                    name.equals("Content-Type", ignoreCase = true)
                }?.second,
                headers = navigation.headers.groupBy({ it.first.lowercase() }, { it.second }),
                baseUri = page.url,
                cookies = navigation.cookiesFor(page.url),
            )
        }
    }

public fun BrowserRequest.validate() {
    require(url.startsWith("http://") || url.startsWith("https://")) { "Expected an HTTP(S) URL" }
    require(timeoutMillis > 0) { "Expected a positive timeout" }
}

/** A browser driver or engine failed to complete the request. */
public class BrowserFailure(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

public class BrowserTimeout(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
