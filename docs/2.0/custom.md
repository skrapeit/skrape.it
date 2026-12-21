# Extend the DSL

Keep the mapping in application code. Choose the smallest public extension point that
covers what you want to change. You can ship any of these in your own module.

| Need | Extension point | Dependency |
| --- | --- | --- |
| Reuse a field or model | Kotlin extension or `Extractor<T>` | `skrapeit-html-parser` |
| Keep your Ktor configuration | `HttpFetcher.withClient(client)` | `skrapeit` |
| Use a cache, test fixture or other transport | `Fetcher<T>` | `skrapeit-fetcher-base`, included in `skrapeit` |
| Use your own browser | `BrowserBackend` | `skrapeit-browser` |
| Replace one part of skrape{it} Browser | `ScriptRenderer` and a single-hop transport | `skrapeit-browser-dom` |

## Name a selection

A Kotlin extension can give a selector a meaning specific to your project.
This one works inside a document, an element or a nested selector.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.selects.CssSelectable

fun CssSelectable.headlines() = ".titleline > a" { eachText }

fun read(html: String) = htmlDocument(html) { headlines() }
```

For whole objects, use a [named extractor](extractors.md). The tree builder and raw DOM
interfaces are internal. Custom matchers can throw `AssertionError` on a mismatch.

## Supply a transport

A fetcher supplies a fresh request builder per call and suspends until it has a response.
For example, replay saved pages through the real request and extraction DSL.

```kotlin
import it.skrape.fetcher.Fetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.extract
import it.skrape.fetcher.skrape

class Replay(private val pages: Map<String, String>) : Fetcher<Request> {
    override val requestBuilder get() = Request()

    override suspend fun fetch(request: Request) = SkrapeResponse(
        body = pages.getValue(request.url),
        baseUri = request.url,
        status = SkrapeResponse.Status(200, "OK"),
        contentType = "text/html",
        headers = emptyMap(),
        cookies = emptyList(),
    )
}

suspend fun replay(html: String): List<String> {
    val source = "https://news.ycombinator.com/"
    return skrape(Replay(mapOf(source to html))) {
        request { url = source }
        extract { ".titleline > a" { eachText } }
    }
}
```

For a real transport, propagate cancellation, honor the timeout and return the final URL
as `baseUri`. [Request and response semantics](fetch.md) also apply to custom fetchers.

## Connect a browser

`BrowserBackend.render(request)` executes the ordered steps and returns a `BrowserSnapshot`.
Here is a minimal adapter for a renderer that accepts plain URLs only.

```kotlin
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserSnapshot

fun plainRenderer(load: suspend (String) -> BrowserSnapshot) = BrowserBackend { request ->
    require(request.steps.isEmpty() && request.headers.isEmpty())
    require(request.proxyConfig == null && request.proxyProfile == null)
    load(request.url)
}
```

In production, pass the deadline to the engine, close owned resources on cancellation and
declare [capabilities](browser.md#choose-a-browser-before-rendering) when known.
Validate unsupported actions before navigation. Report HTTP metadata only for the matching
document. See the [complete browser contract](../../browser/src/commonMain/kotlin/it/skrape/browser/BrowserBackend.kt),
[skrape{it} Browser adapters](../../browser/dom/reference.md#adapters-and-testing) and
[public extension points](../decisions/0001-kmp-first-release.md#supported-extension-points).
