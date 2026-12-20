<img width="150px" height="150px" align="right" src="skrape.png"/>

[![2.0 documentation](https://img.shields.io/badge/skrape%7Bit%7D-2.0%20docs-blue.svg)](docs/2.0/README.md)
[![maven central](https://img.shields.io/maven-central/v/it.skrape/skrapeit.svg?color=0)](https://central.sonatype.com/artifact/it.skrape/skrapeit)
[![skrape-it @ kotlinlang.slack.com](https://img.shields.io/static/v1?label=kotlinlang&message=skrape-it&color=blue&logo=slack)](https://kotlinlang.slack.com/archives/CSPDWD4R4)
[![License](https://img.shields.io/github/license/skrapeit/skrape.it.svg)](https://github.com/skrapeit/skrape.it/blob/master/LICENSE)

[![master build status](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml/badge.svg)](https://github.com/skrapeit/skrape.it/actions)
![last commit](https://img.shields.io/github/last-commit/skrapeit/skrape.it)
[![Codecov](https://img.shields.io/codecov/c/github/skrapeit/skrape.it.svg)](https://codecov.io/gh/skrapeit/skrape.it)
[![JDK](https://img.shields.io/badge/jdk-17-green.svg)](#)

[![contributions welcome](https://img.shields.io/badge/contributions-welcome-brightgreen.svg?style=flat)](https://github.com/skrapeit/skrape.it/issues)
[![GitHub contributors](https://img.shields.io/github/contributors/skrapeit/skrape.it)](https://github.com/skrapeit/skrape.it/graphs/contributors)
[![Donate](https://img.shields.io/badge/-donate-blue.svg?logo=paypal)](https://www.paypal.me/skrapeit)
[![Awesome Kotlin Badge](https://kotlin.link/awesome-kotlin.svg)](https://kotlin.link/?q=Testing)

# skrape{it}

skrape{it} is a Kotlin Multiplatform library for testing and extracting data from HTML and XML.
The shared API offers CSS selectors, a Kotlin DSL, assertions and suspending HTTP requests.

The 2.0.0 line targets JVM 17+, Android API 26+, iOS devices and Apple Silicon simulators, and
Kotlin/JS on Node.js and in browsers. In a browser, HTTP requests follow the host's CORS and
header and cookie rules. Optional backends execute page JavaScript on the JVM and in Android
and iOS WebViews. The Remote backend brings the same Actions DSL to every supported target.
Start with the [2.0 guide and runnable quickstart](docs/2.0/README.md). See the [2.0.0 target matrix](docs/decisions/0001-kmp-first-release.md) and
[release notes](docs/releases/2.0.0.md). Browse the [2.0 documentation](https://docs.skrape.it/)
or use the [1.x archive](https://github.com/skrapeit/skrapeit-docs) for older projects.

## Turn a page into Kotlin objects

[Run the bookshop example and explore the API](docs/2.0/extractors.md) with `2.0.0-rc.2`.

A bookshop has hundreds of books. Read just the staff picks, keep each author's details with
the right book and resolve links against the page URL. The selector says where to look.
Inside the braces, choose what to read.

```kotlin
val author = extractor {
    Author(name = ".name" { text }, city = ".city" { textOrNull })
}

val book = extractor {
    Book(
        title = h2 { text },
        url = "h2 a" { absoluteUrl("href") },
        author = ".byline" { findFirstOrNull(author) },
        tags = ".tag" { eachText },
    )
}

val bookshop = extractor {
    Bookshop(
        name = h1 { text },
        picks = "#staff-picks" {
            article(".book[data-id]") { each(book) }
        },
    )
}

suspend fun staffPicks(url: String): Bookshop = skrape(url, bookshop)
```

`each(book)` runs once per matching article. A missing byline gives `null`, a book without
tags gets an empty list, and a byline missing its required name still fails.
Reuse the mapping offline with `htmlDocument(html, baseUri).extract(bookshop)`.
For an HTTP request with headers or a browser with actions, finish the `skrape` block with
`extract(bookshop)`. See [the browser example](docs/2.0/extractors.md#render-a-page).

<details>
<summary>Write the same mapping inline, without named extractors</summary>

```kotlin
suspend fun staffPicks(url: String): Bookshop = skrape(url) {
    Bookshop(
        name = h1 { text },
        picks = "#staff-picks" {
            article {
                withClass("book")
                withAttribute("data-id")
                each {
                    Book(
                        title = h2 { text },
                        url = "h2 a" { absoluteUrl("href") },
                        author = ".byline" {
                            findFirstOrNull {
                                Author(
                                    name = ".name" { text },
                                    city = ".city" { textOrNull },
                                )
                            }
                        },
                        tags = ".tag" { eachText },
                    )
                }
            }
        },
    )
}
```

</details>

<details>
<summary>Imports and immutable models for both versions</summary>

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.article
import it.skrape.selects.html5.h1
import it.skrape.selects.html5.h2
import it.skrape.fetcher.skrape

data class Author(val name: String, val city: String?)
data class Book(val title: String, val url: String, val author: Author?, val tags: List<String>)
data class Bookshop(val name: String, val picks: List<Book>)
```

</details>

[Read the full guide](docs/2.0/extractors.md) for the sample HTML, selector options, fallbacks,
custom requests, browser actions, local tests and JSON output.

## Installation

The second 2.0 release candidate, [`2.0.0-rc.2`](https://central.sonatype.com/artifact/it.skrape/skrapeit/2.0.0-rc.2),
is available from Maven Central. Use `mavenCentral()` and keep every skrape{it} module on this version.

In a Kotlin Multiplatform Gradle project, add the dependency to `commonMain`. For a JVM or
Android Gradle project, use the same coordinate in the usual dependencies block.

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("it.skrape:skrapeit:2.0.0-rc.2")
        }
    }
}
```

With Maven, use the JVM artifact.

```xml
<dependency>
    <groupId>it.skrape</groupId>
    <artifactId>skrapeit-jvm</artifactId>
    <version>2.0.0-rc.2</version>
</dependency>
```

For development snapshots only, add
`https://central.sonatype.com/repository/maven-snapshots/` and use the version from the
[latest successful snapshot job](https://github.com/skrapeit/skrape.it/actions/workflows/build.yml).
To build against a local publication, see the [consumer examples](examples).

The main artifact includes `skrapeit-fetcher-base` for request and response types and
`skrapeit-fetcher-async` for HTTP calls. Add the HTML matchers and framework integrations
separately when you need them.

For HTML and XML strings alone, use `it.skrape:skrapeit-html-parser` in Gradle or
`it.skrape:skrapeit-html-parser-jvm` in Maven. The [standalone parser](html-parser/README.md) needs no third-party runtime beyond Kotlin. It also targets Linux, macOS, Windows, tvOS, watchOS and Wasm. See its [conformance and performance results](html-parser/README.md#measurements).
Use `it.skrape:skrapeit` for the response extensions `document` and `htmlDocument { … }`.
They resolve relative links against the final URL after redirects.

## Use skrape{it} with AI

Use the [official Agent Skill](skills/skrapeit/SKILL.md) when adding, testing or migrating
skrape{it} in a Kotlin project.

```sh
npx skills add skrapeit/skrape.it --skill skrapeit
```

Use Context7 library ID `/websites/skrape_it` to retrieve examples from the published docs.
[Open the Context7 entry](https://context7.com/websites/skrape_it).

Read the [AI integration guide](https://docs.skrape.it/ai) for machine-readable documentation
and hosted agent tools. The [evaluation tasks](docs/2.0/ai-evaluation.md) exercise Kotlin code
against the version declared by the consumer and use deterministic HTML fixtures.

## Parse and assert

For immutable models, see the [extractor guide](docs/2.0/extractors.md).

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toBe

val link = htmlDocument(
    """<article><a href="/news">Read more</a></article>""",
    baseUri = "https://example.org/",
) {
    "article a" {
        findFirst {
            text toBe "Read more"
            absoluteUrl("href")
        }
    }
}
```

`htmlDocument` takes a decoded string. For XML, use
`xmlDocument("<Feed><Item /></Feed>")` from `it.skrape.core` to apply XML parsing rules.
Use your platform's I/O to read and decode files or streams before parsing.

### Required and optional elements

Choose how to handle missing content at each lookup. For example, an article can require a
headline, have an optional author and contain any number of tags.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toBeNotPresent

val article = htmlDocument("<article><h1>News</h1></article>").findSingle("article")
val headline = article.findFirst("h1").text                   // "News"
val author = article.findFirstOrNull(".author") { text } ?: "Unknown"
val tags = article.findAll(".tag").map { it.text }           // emptyList()
val date = article.findFirstOrNull("time")?.attribute("datetime")
article.findAll(".error").toBeNotPresent
```

| Lookup | No matches | Several matches |
| --- | --- | --- |
| `findAll` | Empty list | All matches in document order |
| `findFirst` / `findLast` | `ElementNotFoundException` | First / last match |
| `findFirstOrNull` / `findLastOrNull` | `null` | First / last match |
| `findSingle` | `ElementNotFoundException` | `IllegalArgumentException` |
| `findSingleOrNull` | `null` | `null` |

These lookups also work in tag and CSS blocks, for example
`article.selection(".author") { findFirstOrNull { text } }`. An optional lookup skips its
block when there is no match. Invalid selectors and errors inside the block still surface.
Use `findByIndexOrNull(1, "p")` for the optional second paragraph or `findByIndex(1, "p")`
when it is required. `parentOrNull` handles elements without a parent.

`attribute("title")` returns `null` for a missing attribute and `""` for `title=""`.
HTML attribute names are case-insensitive. XML preserves case.

### Links and images

Use `links` and `images` for every occurrence. To keep just the first occurrence of each
pair, use `distinct()`. To keep one entry per URL regardless of its label, use `distinctBy`.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.selects.links

val page = htmlDocument(
    """
    <a href="/1">Read</a><a href="/2">Read</a><a href="/1">Read</a>
    <img alt="Logo" src="a.png"><img alt="Logo" src="b.png"><img alt="Logo" src="a.png">
    """.trimIndent(),
)
val allUrls = page.links.map { it.url }             // [/1, /2, /1]
val uniqueLinks = page.links.distinct()              // Read + /1, Read + /2
val allImages = page.images                         // three occurrences
val uniqueImages = page.images.distinct()             // Logo + a.png, Logo + b.png
val byUrl = page.findAll("a[href]").links.distinctBy { it.url }
```

`Link(text, url)` uses visible text and the original `href` on any element with that
attribute, including `<link>`. Select `a[href]` to limit the result to anchors.
`Image(altText, url)` uses `img[src]` and distinguishes missing alt text (`null`) from an
empty alt (`""`). Relative URLs stay relative. Use `absoluteUrl("href")` or
`absoluteUrl("src")` on the element to resolve them against the document base URI.

The same properties work on a document, an element and a list of selected elements.
For lists, import the corresponding extensions from `it.skrape.selects`. Each selected
subtree includes its root. Overlapping subtrees visit the same DOM node only once.
Visit all occurrences with `page.links.forEach { link -> println(link.url) }` or
`page.images.forEach { image -> println(image.altText) }`.

### Assertions on optional content

| Expectation | Missing value | Present but empty |
| --- | --- | --- |
| `attribute("title") toBe null` | Passes | Fails |
| `attribute("title") toBe ""` | Fails | Passes |
| `attribute("title") toNotContain "draft"` | Fails | Passes |
| `findFirstOrNull("p").toBePresent` | Fails | Passes for `<p></p>` |
| `findAll(".error").toBeNotPresent` | Passes for zero matches | Fails even for an empty element |

Both `toContain` and `toNotContain` require text. The string `"null"` is ordinary text.
Media type checks against `ContentType` also require a header, including `toBeNot`.
Use `contentType toBe null` to check for an absent header. A present but empty header
passes `toBeNot` and fails `toBe` and `toContain` for any listed media type. A mismatch raises an
`AssertionError`. The optional kotlinx.html matchers require an element even when
checking for empty inner markup.

### Match markup with kotlinx.html

Add `it.skrape:skrapeit-assertions-kotlinx-html:2.0.0-rc.2` to your test dependencies.
This optional module brings in the kotlinx.html DSL. Use `toMatchHtml` for the selected
element or `toHaveInnerHtml` for its contents.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.matchers.toHaveInnerHtml
import it.skrape.matchers.toMatchHtml
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span

val card = htmlDocument("""<div class="bar foo" id="xx"><span>Hello</span></div>""").findFirst("div")
card toMatchHtml {
    div("foo bar") {
        id = "xx"
        span { +"Hello" }
    }
}
card toHaveInnerHtml { span { +"Hello" } }
```

The matchers ignore attribute order and compare class names as a set. Child order, text
including whitespace, and other attribute values must match. Passing a missing element
from `findFirstOrNull` to a matcher raises an assertion error, even for empty expected content.

## Fetch and extract

Use `skrape(pageUrl, read)` for a simple GET and `extract(read)` for a configured request.
The [extractor guide](docs/2.0/extractors.md) shows how to share a mapping across sources.
If you are upgrading from rc.1, [check the changed response names](docs/2.0/migration.md#dsl-changes-after-rc1).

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
A missing heading raises `ElementNotFoundException`. The [runnable example](examples/published-kmp)
checks both cases against a local server.

Import `it.skrape.fetcher.extract` to return an HTML value
directly with `extract { "h1" { text } }` or `extract(readArticle)`. Use `response` for the
status, headers or raw body. The [migration guide](docs/2.0/migration.md#switch-to-extract) also shows how to populate a mutable model.

In the HTTP DSL, finish configuring the request before reading the response. The first
`response` or `extract` block sends the request. Later blocks in the same `skrape` call share
that outcome, including a failure or cancellation. For example, reading the status and
body separately sends a POST only once.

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
client after a request times out. The [published JVM consumer](examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedClientTest.kt)
exercises this contract. The [module decision](docs/decisions/0001-kmp-first-release.md#ktor-integration)
lists the two public Ktor integration points.

### Request proxies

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
[remote browser profile](browser/remote/README.md#proxy-profiles).
See the [proxy guide and support matrix](docs/decisions/0003-request-proxies.md)
for Byteful, MangoProxy, SOCKS5, browser routing and separate site and CONNECT headers.

### Request timeouts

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
`BrowserTimeout`. The [remote renderer](browser/remote/README.md) can enforce a lower limit.

### Handling failures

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
and client plugins can report their own exceptions. See the [migration table](#moving-from-1x-to-200).

### Redirects and headers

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

### Query parameters and form fields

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

## Browser rendering on Android and iOS

Use the optional [`it.skrape:skrapeit-browser-webview` module](browser/webview/README.md) to
render JavaScript and submit forms on the device with a detached Android WebView or WKWebView.
Both backends implement the shared `BrowserBackend` contract.

## Browser rendering on JVM

Start with HTTP when the response already contains the data. For content added by
JavaScript, try [domBrowser](browser/dom/README.md) on a supported JVM host.
Use HtmlUnit for simple interactions when you need a pure JVM runtime. Choose
Playwright or CDP with Chromium when the result depends on layout, graphics or
browser APIs the lighter engines lack. Check the actual values your selectors
return on representative pages before changing engines.

These optional backends share the browser Actions DSL.

| Backend | Artifact | Runtime |
| --- | --- | --- |
| Playwright | `it.skrape:skrapeit-browser-playwright` | Automatically prepares Headless Chromium on first use. [Setup and container example](browser/playwright/README.md) |
| Direct CDP | `it.skrape:skrapeit-browser-cdp` | Supplied Chromium with direct keyboard and mouse input. [Setup and selector support](browser/cdp/README.md) |
| Lightpanda | `it.skrape:skrapeit-browser-lightpanda` | Automatically prepares Lightpanda for JavaScript and common DOM workflows. [Setup and capabilities](browser/lightpanda/README.md) |
| Moli Fetch | `it.skrape:skrapeit-browser-moli` | Automatically prepares Moli on Linux, macOS and Windows for HTML rendering and a selector wait. [Setup](browser/moli/README.md) |
| [DOM](browser/dom/README.md) | `it.skrape:skrapeit-browser-dom` | Bundled QuickJS-NG on Linux x64 and ARM64 or Apple Silicon. Runs scripts in a fresh process per document. |
| HtmlUnit | `it.skrape:skrapeit-browser-htmlunit` | In-process JavaScript rendering and form interaction on Java 17 or newer. |

### Choose a browser before rendering

Call `capabilities(steps)` with the exact action list. This does not start the browser or
download a runtime. A null action set means support is unknown. Use `maxWaits` to check a
limit on CSS waits. For example, choose an engine that can submit a form with Enter.

```kotlin
import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserStep
import it.skrape.browser.Key

fun keyboardBackend(engines: List<BrowserBackend>): BrowserBackend? {
    val steps = listOf(BrowserStep.Fill("input", "Kotlin"), BrowserStep.Press(Key.Enter))
    return engines.firstOrNull { engine ->
        val actions = engine.capabilities(steps).actions.orEmpty()
        BrowserAction.FILL in actions && BrowserAction.PRESS in actions
    }
}
```

| Backend and action mode | Actions | HTTP metadata on success |
| --- | --- | --- |
| Moli Fetch | No action or one CSS wait | Guaranteed |
| Lightpanda with no action or one CSS wait | Render or wait | Guaranteed |
| Lightpanda with other actions | All five actions | Unsupported |
| DOM, HtmlUnit, Playwright, direct CDP | Wait, fill, click, press and JavaScript | Conditional on a matching document response |
| Android WebView | All except press | Conditional on a main-document HTTP error |
| WKWebView | All except press | Conditional on a matching WebKit response |
| Remote or custom backend without a declaration | Unknown | Unknown |

`capabilities(steps).proxy` and `requestHeaders` describe the network options for the
selected mode. Call `backend.capabilities(request.steps).validate(request)` to check a
combination before rendering. Unsupported options raise `UnsupportedBrowserOption`.

`capabilities(steps).navigation` describes `status`, `headers`, `cookies` and `responseUrl`
separately. Headers and cookies reflect what the engine exposes and can be empty. Browser
cookie storage can contain additional values. The DSL checks the entire sequence before
rendering. An `UnsupportedBrowserAction` names the backend, action and step. It is separate
from a runtime failure or timeout. A remote client learns about unsupported steps from the
[server](browser/remote/README.md).

Use `val page = backend.render(request)` to read `page.html`, `page.url` and
`page.navigation?.status`. A history change can leave the final URL without a matching
response. `backend.asFetcher()` requires an HTTP status. It throws `NavigationUnavailable`
before starting a known HTML-only mode. Conditional and unknown modes can execute actions
before that exception if the response is absent or belongs to a different URL. After a URL
change, the adapter requires a matching `responseUrl`. A fragment change alone keeps the same document. Avoid retrying actions automatically.

### Extract from a rendered page

Import `it.skrape.browser.extract` and pass the same mapping used
for local HTML or HTTP. The first `response` or `extract` runs the actions. Both read the
same snapshot, even if the backend has no HTTP metadata. Call `render()` explicitly to
run the actions again. This can submit a form twice. A failed or cancelled render also
requires explicit retry. Start a new `skrape` block to change the request.

[Run the browser example](docs/2.0/extractors.md#render-a-page) with the bookshop mapping.

### HtmlUnit

Add `it.skrape:skrapeit-browser-htmlunit:2.0.0-rc.2` for the optional JVM backend. It brings the
shared `it.skrape:skrapeit-browser` API and runs on Java 17 or newer without a separate browser
executable. HtmlUnit logs through Apache Commons Logging. The application can supply its own
SLF4J provider or Log4j implementation and configure logging as usual.

```kotlin
import it.skrape.browser.htmlDocument
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.browser.skrape

suspend fun renderedTitle(pageUrl: String): String = skrape(HtmlUnitBackend()) {
    request {
        url = pageUrl
        actions {
            javascript("""
                document.title = document.title.trim()
            """)
        }
    }
    response { htmlDocument { titleText } }
}
```

For blocking JVM callers, use `it.skrape.browser.skrapeBlocking(HtmlUnitBackend()) { ... }`
with the same browser DSL.

`javascript` runs statements in the current page in action order. IntelliJ can
inject JavaScript highlighting and inspections into the string. Use `waitFor`
to observe DOM changes after starting asynchronous work. Without actions, the backend
waits for background scripts within the request timeout. Inline `renderHtml` waits up to
five seconds for background scripts. Script support depends on the selected engine.
The [browser comparison](examples/browser-poc/README.md) includes additional adapters and their runtime trade-offs.

## Remote browser rendering on KMP

Use the optional [`it.skrape:skrapeit-browser-remote` module](browser/remote/README.md) to run
the same Actions DSL from JVM, Android, iOS, Kotlin/JS in the browser or Node.
The [container example](examples/playwright-jvm/README.md) can serve requests using its bundled Chromium runtime.

To add a renderer, implement [`BrowserBackend`](browser/src/commonMain/kotlin/it/skrape/browser/BrowserBackend.kt)
in an optional module. The browser DSL works with any implementation of that interface.

## JVM test integrations

| Integration | Test dependency | Use |
| --- | --- | --- |
| [Ktor](extension/ktor/README.md) | `it.skrape:skrapeit-extension-ktor:2.0.0-rc.2` | Parse a client response in `testApplication` with `expectHtml`. |
| [Spring MockMvc](extension/mock-mvc/README.md) | `it.skrape:skrapeit-extension-mock-mvc:2.0.0-rc.2` | Assert HTML in a MockMvc test with `andExpectHtml`. |

## Extending the DSL

Implement [`Fetcher<T>`](examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedImportsTest.kt)
to supply a suspending transport. Give each call a fresh request builder and return a
`SkrapeResponse`. Response headers and cookies are copied when the response is constructed.
Implement [`BrowserBackend`](examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedRemoteTest.kt)
to render a page and return a `BrowserSnapshot`. Declare capabilities when known and validate
the steps before performing actions. The [module guide](docs/decisions/0001-kmp-first-release.md#supported-extension-points)
lists the public receivers and entry points.

## Moving from 1.x to 2.0.0

**Already on rc.1?** The [DSL migration table](docs/2.0/migration.md#dsl-changes-after-rc1)
covers response names, selectors, filters, assertions, proxy assignments and render reuse.

[Run the migration examples](docs/2.0/migration.md) against staged artifacts and a local HTTP server.

The 2.0 HTTP API uses `it.skrape.fetcher` for requests, responses and fetchers. If you tried
an earlier 2.0 snapshot, update these Kotlin imports. This Kotlin rename leaves the current Maven coordinates unchanged.

| Earlier snapshot | 2.0 Kotlin API |
| --- | --- |
| Engine-specific exceptions | [Catch the typed failures](#handling-failures) for transport errors, timeouts and invalid CSS. |
| Direct construction of `Scraper` or access to `Scraper.fetcher` | Pass the fetcher to `skrape(fetcher) { … }`. Keep your own reference to the fetcher. |
| Direct `CssSelector` construction or `CssSelector.doc` | Keep a reference to the document and create a scoped selector with `selection("article") { … }`. |
| Constructing or copying request builders | Use `url { queryParam { … } }` and `body { json { … } }` in a request. Use `Request.copy()` to retain the encoded request. |
| Destructuring or comparing `UrlBuilder` instances | Read `protocol`, `host`, `port`, `path` and `fragment` directly. Builders now use identity equality. Compare the rendered URLs for value equality. |
| `generalAssertion` or `statusAssertion` | Use the typed matchers, or raise `AssertionError` in your own matcher. |
| Integer `Request.timeout` and `BrowserRequest.timeoutMillis` | Use [`timeout = 5.seconds`](#request-timeouts) or `timeout = value.milliseconds` for either request. Use `maxTimeout` on `RemoteRenderer`. |
| `it.skrape.fetcher.Result` | `it.skrape.fetcher.SkrapeResponse`. Use Kotlin's `Result<SkrapeResponse>` to represent success or failure. |
| `it.skrape.fetcher.NonBlockingFetcher<T>` | Implement `it.skrape.fetcher.Fetcher<T>` with a suspending `fetch` function and a fresh request builder. |
| `it.skrape.fetcher.AsyncFetcher` | `it.skrape.fetcher.HttpFetcher` in `skrapeit-fetcher-async`. Its calls suspend, including when a client is supplied. |
| `it.skrape.fetcher.ContentType` | The raw header is a nullable `String?`. Use `SkrapeResponse.contentType` directly. |
| `it.skrape.matchers.ContentTypes` | Import `it.skrape.matchers.ContentType` for typed checks such as `contentType toBe ContentType.TEXT_HTML`. |

| In 1.x | In 2.0.0 |
| --- | --- |
| `relaxed = true` on a document or framework extension | Use [optional lookups](#required-and-optional-elements). `findAll` always returns a list. For the former empty-text fallback use `findFirstOrNull(selector)?.text.orEmpty()`. |
| Single-element `isPresent` / `isNotPresent` | Check the nullable result against `null`. For assertions, use `findFirstOrNull(selector).toBePresent` or `findAll(selector).toBeNotPresent`. |
| `findSecond`, `findThird`, `findSecondLast` | Use `findByIndex(1)`, `findByIndex(2)` or `findAll { get(lastIndex - 1) }` in a selector block. |
| `attribute(key)` with missing values | Returns `null`. Call `.orEmpty()` to treat missing and empty alike. The `eachAttribute` and `eachDataAttribute` properties now keep one map per element. |
| Link and image maps | [Use `links` and `images`](#links-and-images) to keep all occurrences or call `distinct()` for unique pairs. |
| `import it.skrape.skrape` | Import `it.skrape.fetcher.skrape` for default HTTP and custom fetchers. On the JVM, import `it.skrape.fetcher.skrapeBlocking` for blocking calls. |
| Parser and fetcher modules used together | For response parsing add the main artifact. Keep `it.skrape.core.document` and `it.skrape.core.htmlDocument`, or pass the body and base URI to the standalone parser. |
| `skrape(HttpFetcher)` and blocking extraction | The new `HttpFetcher` suspends. Use `skrapeBlocking { ... }` on the JVM or `skrape { ... }` from a coroutine. |
| Reflection-based model population | [Return the model from `response`](#fetch-and-extract) or [migrate to `extract`](docs/2.0/migration.md#switch-to-extract). |
| Public Jsoup nodes | Use `Doc` and `DocElement` for selections, text and attributes. |
| Parser file and charset overloads | Read and decode the input before calling `htmlDocument` or `xmlDocument`. |
| `BrowserFetcher` | Add `it.skrape:skrapeit-browser-htmlunit` and use `it.skrape.browser.skrape(HtmlUnitBackend())` or the matching `skrapeBlocking` overload. |
| `htmlDocument(html, jsExecution = true)` | Use `HtmlUnitBackend().renderHtml(html)` from the optional JVM module and parse the returned HTML. |
| Per-request proxy and relaxed TLS options | Use [request proxies](#request-proxies) where supported. For custom TLS, supply a Ktor client to `HttpFetcher.withClient(client)` and configure any proxy there too. |
| Single-value response header map | Use `SkrapeResponse.headers` or `headerValues(name)` for lists of values. `header(name)` returns the first value. |
| Maven artifact `skrapeit` | Use `it.skrape:skrapeit-jvm` for Maven JVM projects. |

## Get in touch
If you need help, have questions on how to use skrape{it} or want to discuss features please don't hesitate to use the projects discussions section on [GitHub](https://github.com/skrapeit/skrape.it/discussions) or raise an [issue](https://github.com/skrapeit/skrape.it/issues) if you found a bug.

* Issues: You can raise issues on [GitHub](https://github.com/skrapeit/skrape.it/issues).
* Discussions / Questions: Use the [Discussions section](https://github.com/skrapeit/skrape.it/discussions) or join the [#skrape-it](https://kotlinlang.slack.com/archives/CSPDWD4R4) channel on the Kotlin Slack.
* Twitter: Follow [@skrape_it](https://twitter.com/skrape_it) on Twitter for updates and release notifications.
* Stackoverflow: post or search issues on [Stackoverflow](https://stackoverflow.com/search?q=skrape)

## :sparkling_heart: Support the project
Skrape{it} is and always will be **free and open-source**. I try to reply to everyone needing help using these projects. Obviously,
the development, maintenance takes time.

However, if you are using this project and be happy with it or just want to encourage me to continue creating stuff or fund the caffeine and pizzas that fuel its development, there are few ways you can do it :-
- **Starring and sharing the project** :rocket: to help make it more popular
- Giving proper credit when you use skrape{it}, tell your friends and others about it :smiley:
- Sponsor skrape{it} with a one-time donations via PayPal by just click this button → [![Donate](https://img.shields.io/badge/-donate-blue.svg?logo=paypal)](https://www.paypal.me/skrapeit) or use the GitHub sponsors program to support on a monthly basis :sparkling_heart:

[![Stargazers repo roster for @skrapeit/skrape.it](https://reporoster.com/stars/skrapeit/skrape.it)](https://github.com/skrapeit/skrape.it/stargazers)
