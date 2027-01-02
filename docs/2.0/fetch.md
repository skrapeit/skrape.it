# Fetch and extract

Use HTTP when the server sends the data in its first response. For a saved
page, [parse it directly](parse.md). For content created by JavaScript,
[choose a browser](browser.md).

[Install the library](install.md). Pass a URL and an [extractor](extractors.md)
to `skrape(pageUrl, read)` for a GET. Use a request block to check status,
set headers or change the method.

## Example of a checked response

The first function reads the title after checking the status. The second
builds an article with a required heading and an optional author.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Fetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import it.skrape.matchers.toBe

suspend fun fetchTitle(pageUrl: String): String = skrape {
    request { url = pageUrl }
    response {
        status { code toBe 200 }
        htmlDocument { titleText }
    }
}

data class Article(val title: String, val author: String?)

suspend fun fetchArticle(
    pageUrl: String,
    fetcher: Fetcher<Request> = HttpFetcher,
): Article = skrape(fetcher) {
    request { url = pageUrl }
    response {
        htmlDocument {
            Article(
                title = findFirst("h1").text,
                author = findFirstOrNull(".author") { text },
            )
        }
    }
}
```

Return an immutable value directly from `response`. A missing author becomes `null`.
A missing heading raises `ElementNotFoundException`. The [runnable example](../../examples/published-kmp)
checks both cases against a local server.

Import `it.skrape.fetcher.extract` to return an HTML value
directly with `extract { "h1" { text } }` or `extract(readArticle)`. Use `response` for the
status, headers or raw body.

In the HTTP DSL, finish configuring the request before reading the response. The first
`response` or `extract` block sends the request. Later blocks in the same `skrape` call share
that outcome, including a failure or cancellation. For example, reading the status and
body separately sends a POST only once. On JVM and Android the default OkHttp
client also marks mutation bodies as single-use. A disconnect or a 503 with
`Retry-After: 0` leaves retry decisions to the caller. A supplied client uses
its own retry policy.

```kotlin
import it.skrape.fetcher.Method
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun submit(urlToPost: String) = skrape {
    request {
        url = urlToPost
        method = Method.POST
    }
    val code = response { status.code }
    val text = response { body }
    code to text
}
```

Call `scrape()` explicitly to send the current request and replace the stored outcome.
After the first fetch, another `request { ... }` throws `IllegalStateException`.
Start a new `skrape` block for a different request. Directly editing a mutable
`preparedRequest` does not invalidate the response. Only an explicit `scrape()` picks
up such edits. Never mutate the request during a fetch.

`skrape { ... }` uses the shared `HttpFetcher`, which selects the default Ktor engine for
the current target. To use your own client, call `skrape(HttpFetcher.withClient(client))`
and close the client when your application is done with it. Set proxies, TLS, redirects and
timeout support in that client. For example, install Ktor's `HttpTimeout` plugin to enable request timeouts.
A supplied client controls redirects even if `Request.followRedirects` differs. You can reuse the
client after a request times out. The [published JVM consumer](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedClientTest.kt)
exercises this contract. The [module decision](../../docs/decisions/0001-kmp-first-release.md#ktor-integration)
lists the two public Ktor integration points.

## Request proxies

On JVM and Android, add `proxy = "http://localhost:8080"` to the HTTP `request` block.
Use the same syntax for a browser render. For a gateway with authentication, keep the
login and password separate from the endpoint.

```kotlin
import it.skrape.fetcher.proxyConfig
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun status(hostname: String, portNumber: Int, login: String, secret: String): Int {
    val gateway = proxyConfig {
        host = hostname
        port = portNumber
        username = login
        password = secret
    }
    return skrape {
        request {
            url = "https://example.org"
            proxyConfig = gateway
        }
        response { status.code }
    }
}
```

For a single request you can also write `proxy { host = hostname; port = portNumber }`.
Use a trusted connection to an HTTP gateway. HTTPS protects the destination traffic
inside the tunnel, while the initial proxy handshake travels in clear text.
`HttpFetcher.withClient` rejects request overrides. JS and iOS can select a
[remote browser profile](../../browser/remote/README.md#proxy-profiles).
See the [proxy guide and support matrix](../../docs/decisions/0003-request-proxies.md)
for Byteful, MangoProxy, SOCKS5, browser routing and separate site and CONNECT headers.

## Request timeouts

Use Kotlin `Duration` for both HTTP and browser requests. Both default to `5.seconds`.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.fetcher.Request
import kotlin.time.Duration.Companion.seconds

val http = Request(url = "https://example.org/", timeout = 5.seconds)
val browser = BrowserRequest(url = http.url, timeout = 15.seconds)
```

Set `timeout` inside `request { … }` to override the default. Built-in fetchers and backends
accept 1 through 2,147,483,647 whole milliseconds. They reject zero, negative, infinite,
fractional-millisecond and larger values with `IllegalArgumentException` before sending.
Custom engines can use `requestTimeoutMillis(timeout)` for the same checked conversion.
Cancelling the calling coroutine stops the client call. A remote server may still finish
its actions before its deadline. A browser deadline raises
`BrowserTimeout`. The [remote renderer](../../browser/remote/README.md) can enforce a lower limit.

## Handling failures

Use an optional lookup for expected missing content. An invalid selector still fails.
The shared base type for operational failures is `it.skrape.SkrapeException`. Catch the
more specific `it.skrape.SkrapeTimeoutException` first when handling deadlines separately.

| Situation | What the caller receives |
| --- | --- |
| Required selection missing | `it.skrape.selects.ElementNotFoundException`, now a `SkrapeException` |
| CSS rejected by the parser | `it.skrape.selects.InvalidSelectorException` with the selector and parser cause |
| Several matches for `findSingle`, invalid arguments or an invalid timeout | `IllegalArgumentException` |
| HTTP transport I/O failure | `it.skrape.fetcher.FetchException` with the original cause. By default an HTTP error status is a normal response. |
| HTTP request, connect or socket timeout | `SkrapeTimeoutException` with the transport cause |
| Unsupported browser step | `it.skrape.browser.UnsupportedBrowserAction`, a subtype of `UnsupportedOperationException` |
| HTTP metadata unavailable for the fetcher adapter | `it.skrape.browser.NavigationUnavailable`, a subtype of `IllegalStateException` |
| Browser driver failure | `it.skrape.browser.BrowserFailure`, now a `SkrapeException` |
| Browser deadline | `it.skrape.browser.BrowserTimeout`, now a `SkrapeTimeoutException` |
| Matcher mismatch | `AssertionError` |
| Cancellation, including a caller's `withTimeout` | The coroutine's `CancellationException` |

If you previously caught Ktor's `HttpRequestTimeoutException`, catch `SkrapeTimeoutException`
instead. Existing catches for missing elements, browser failures and browser timeouts still work.
Exceptions from selection and response callbacks propagate. Custom fetchers, browser engines
and client plugins can report their own exceptions.

## Redirects and headers

The default `HttpFetcher` uses the final response URL as the base for relative links, including
on Node and in browsers. With `followRedirects = false`, Node exposes the redirect status and
`Location`, while browser Fetch produces status `0` with empty headers and body. A client
supplied through `withClient` uses the response URL reported by that client. [Ktor JavaScript
engine](https://ktor.io/docs/client-engines.html#js) · [Fetch redirect behavior](https://developer.mozilla.org/en-US/docs/Web/API/Response/type)

`SkrapeResponse.headers` maps each header name to a list of values. Use `headerValues(name)` to
look up all available values case-insensitively or `header(name)` for the first value.
Read `body`, `status.code`, `status.message` and `cookies` inside `response`. To convert a value,
return it directly, for example `response { header("Retry-After")?.toIntOrNull() }`.
Fetch can combine repeated headers into a single comma-separated value. Browsers also hide
`Set-Cookie` from JavaScript. [Fetch response headers](https://developer.mozilla.org/en-US/docs/Web/API/Headers/getSetCookie)

With `HttpFetcher`, `header("Content-Type")` returns the first value supplied by
the transport. `contentType` formats the parsed media type with compact parameter
separators. For example, `text/plain; name="two words.txt"` becomes
`text/plain;name="two words.txt"`. If the header is missing, blank or rejected
by Ktor's media type parser (for example, `bogus`), `contentType` is `null` and
the fetcher reads the body as UTF-8. You can still inspect an invalid header
with `header("Content-Type")`.

For blocking JVM callers, use `skrapeBlocking`. It waits on the calling thread and returns
the result. You can also pass a fetcher explicitly as `skrapeBlocking(fetcher) { ... }`.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.fetcher.response
import it.skrape.fetcher.skrapeBlocking

fun fetchTitleBlocking(pageUrl: String): String = skrapeBlocking {
    request { url = pageUrl }
    response { htmlDocument { titleText } }
}
```

Set request data inside the `request` block. Use `headers = mapOf(...)` to replace the
header map or `headers { ... }` to add or update entries. The last value for a header name
wins, ignoring case. This also applies to the content type set by `body { ... }`.

```kotlin
import it.skrape.fetcher.Method
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

suspend fun submit(pageUrl: String): Int = skrape {
    request {
        url = pageUrl
        method = Method.POST
        headers {
            "Accept" to "application/json"
            "Accept-Language" to "en"
        }
        body { json { "name" to "Lena \"L\" Müller" } }
    }
    response { status.code }
}
```

## Query parameters and form fields

Pass decoded keys and values to the builders. `queryParam` appends to the existing query,
including repeated names. Use `replaceQuery { ... }` to replace it or `replaceQuery {}` to clear it.

```kotlin
import it.skrape.fetcher.Request

val search = Request(url = "https://example.test/search?lang=en").apply {
    url {
        queryParam {
            "q" to "A&B"
            "tag" to "a"
            "tag" to "b"
            +"preview"
        }
    }
}
// https://example.test/search?lang=en&q=A%26B&tag=a&tag=b&preview
```

In a query, `"key" to null` and `+"key"` both produce a flag. An empty string produces
`key=`, and the string `"null"` produces `key=null`. A list produces one comma-separated
value. To send repeated fields, supply the key more than once.
When Ktor would regroup repeated names or discard flags, the HTTP adapter sends the
encoded query as one unit. Custom Ktor plugins that inspect such requests should use
`url.encodedQuery` on the built URL to see the original order.

`body { form { "q" to "A&B + C" } }` produces `q=A%26B+%2B+C`. Form fields keep their
order, including repeated names. An empty form field produces `key=`, and a null
form value retains its literal `null` text.

`"discount" to null` works without a cast. It produces JSON `null`,
the form field `discount=null` or a query flag. Header values must be strings. Write
`"X-Retries" to retries.toString()`. Forms accept strings, numbers, booleans and null.
JSON also accepts nested `json { … }` objects and lists. An unsupported value in a header,
form or JSON field raises `IllegalArgumentException` naming the field before sending.
Use `form(encodedString)` or `json(serializedString)` for a body that is already encoded.
