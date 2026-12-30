# Migrate to 2.0

[1.x archive](https://github.com/skrapeit/skrapeit-docs) · [Install the release candidate](install.md)

Moving from rc.2? Check HTML recovery, the Kotlin compiler warnings and [browser changes](#browser-rendering).

Coming from rc.1? Start with [DSL changes after rc1](#dsl-changes-after-rc1)
and [Switch to extract](#switch-to-extract).

The 1.x snippets follow the [1.2.1 API](https://github.com/skrapeit/skrape.it/tree/1.2.1).
Run the replacements in the [independent consumer](../../examples/published-kmp/README.md).
It resolves the published coordinates and serves its HTTP pages locally.

## Rehearse a browser upgrade

1. Keep the existing application and its full dependency set. Stage the
   candidate in a separate repository. Record the artifact checksums,
   host and engine version so a reused snapshot version cannot hide a change.
2. Run the existing JVM classes with the old artifacts, then with the candidate
   in a fresh JVM. Rebuild the [consumer](../../examples/published-kmp/README.md)
   separately against the candidate to check named calls and exhaustive
   `when` expressions. Compare extracted values and count requests.
3. Keep the complete JVM DOM artifact with its bundled workers. For the
   [desktop preview](../decisions/0007-native-dom-worker.md), switch the
   companion executable and its verified digest together with the library.
   Check a saved page before allowing network access.
4. For [Remote](../../browser/remote/README.md), test old clients against the
   new renderer first. Check both ordinary requests and named proxy profiles
   if you use them. Keep the old endpoint available until clients have moved.
5. To roll back, stop new work and check the outcome of any pending submission.
   Restore clients and their pinned dependencies before retiring the new
   renderer. Repeat the original read-only checks in a fresh process. Never
   resend a submission automatically after a timeout.

## HTML recovery and XML character conversion

The development build adds [`pageMetadata`](extractors.md#read-a-link-preview) to the standalone
parser. Existing `titleText` calls keep their behavior. The new extractor returns a nullable title,
retains competing declarations and resolves URLs without loading resources.

For JSON-LD, the development build adds
[`jsonLdBlocks`](extractors.md#inspect-json-ld-offers). Keep using `textContent`
for an individual script or extract all matching blocks with their positions.
Pass your JSON decoder to `block.decode` to limit input length and nesting.
The standalone parser has no new dependency.

`DocElement.textContent` is an optional [DOM-compatible text accessor](extractors.md#choose-the-text-to-extract).
Existing `text`, `ownText` and `wholeText` calls keep their whitespace and line break behavior.

The built-in [HTML parser](../../html-parser/README.md) replaces Ksoup and follows the HTML parsing rules for malformed markup.
Review code that relies on whitespace at document boundaries, comments after the
root, misnested formatting, table text, or child elements of `select`. For example,
`htmlDocument("<table>loose<tr><td>cell").findFirst("table").text` returned `"loose cell"`
in 1.2.1 and rc.2. It now returns `"cell"` because the parser moves `loose` before the table.
The [standalone parser test](../../examples/published-kmp/parser/src/commonTest/kotlin/it/skrape/consumer/ParserTest.kt)
shows how to select rows under the implied `tbody`. The usual HTML and XML entry points keep
their signatures. [XML character conversion](extractors.md#adapt-html-characters-for-xml)
is opt-in. Very large expansions during formatting recovery or copying selected
content can throw `IllegalArgumentException` to avoid returning an incomplete tree.

When comparing results, check URLs with ports, query strings containing other URLs
and paths with consecutive slashes. The resolver keeps those parts distinct.
CSS selectors accept spaces around the offset sign in `:nth-child(2n + 1)` and
reject the missing sign in `:nth-child(2n1)`. A missing attribute value in
`[lang=]` or `[lang= ]` raises `InvalidSelectorException`, even with
`findFirstOrNull`. Use `[lang='']` to match an empty value or `[lang]` to check
for the attribute's presence. Nested lookups such as
`list.findAll("li + li")` can match siblings directly under the selected element.
A non-empty selector searches its descendants. Markup comparisons include nested
template contents. XML retains attributes on wide tags, preserves non-ASCII
element names and decodes `&#128;` as U+0080. HTML maps that reference to the euro sign.

XML tag selectors now respect case. Where RC.2 could match both `<Item>` and
`<item>` with `findAll("Item")`, use `findAll("Item, item")` to select both.
This also applies to namespace prefixes and `:nth-of-type` counting. In XML,
`images` collects `img[src]` elements. Use `findAll("IMG[src]")` for uppercase
tags. HTML tag lookups remain case-insensitive.

### Main content after rc.3 (unreleased)

Existing CSS selectors keep their behavior. If the layout varies, import
`it.skrape.core.mainContent` and inspect the [selection and its reason](extractors.md#choose-the-main-article)
before reading `element?.text`. To require a known block, supply its selector.
The parser returns no element on ambiguous input. Markdown remains optional.

### Table extraction after rc.3 (unreleased)

Existing row and cell selectors keep their behavior. If you manually track
merged cells, import `it.skrape.core.tableGrid` and call
`val grid = page.findSingle("table").tableGrid()` to expand spans once.
The parser already excludes recognized header rows from `grid.rows`.
Use column indices for repeated headings. See the
[timetable and CSV example](extractors.md#map-a-timetable-with-merged-cells).

## Kotlin 2.5 and changes in the 2.0 release candidate

These changes require no new compiler flags or opt-ins in consumer projects. Kotlin 2.5's default
[return value checker](https://kotlinlang.org/docs/unused-return-value-checker.html)
warns when you discard a nested JSON object, credentials from `basic` or `bearer`, a map
from `buildHeaders`, an `extractor`, a parsed document or the Boolean from `matchesHtml`
or `matchesInnerHtml`. These warnings can fail a build that treats warnings as errors.

For example, the inner `json` call creates an object. Assign it to a key so it appears in the
body. Likewise, set the authentication property to use the credentials.

```kotlin
request {
    authentication = bearer(token)
    body { json { "child" to json { "id" to 7 } } }
}
```

A parser block or an `extract` block can still just run assertions. A required lookup such as
`findFirst("h1")` can still be used to check presence. See the [compiler examples](../../examples/published-kmp/ReturnValues.kt).

| Area | Behavior to check when upgrading |
| --- | --- |
| Nested selectors | In `"article" { findAll("p, a") }`, both alternatives stay inside articles. Filters on a group apply to every alternative. |
| Cookies | Names like `Path`, `Domain` and `Max-Age` no longer set attributes. Only the parts after the first semicolon do. |
| URL edits | `url { ... }` accepts HTTP, HTTPS, FTP and file URLs. Editing an unsupported scheme throws `IllegalArgumentException` and leaves the original URL intact. Assign a custom fetcher's URL directly with `url = ...`. |
| Numeric assertions | `isInteger`, `isDecimal` and `isNumeric` allow a leading minus. `"-2.5".isDecimal` succeeds. Decimals need ASCII digits on both sides of the dot. `containsNumeric` also finds ASCII digits across lines. |
| Diagnostics | Request descriptions omit URLs, bodies and header and cookie values. Cookies and browser fill actions omit their values. Read the corresponding properties directly if needed. |

## Dependencies and imports

| 1.x | 2.0 |
| --- | --- |
| Gradle `implementation("it.skrape:skrapeit:1.2.1")` | [`implementation("it.skrape:skrapeit:2.0.0-rc.3")`](../../examples/published-kmp/build.gradle.kts) in `commonMain` or the JVM dependencies |
| Maven `it.skrape:skrapeit:1.2.1` | [`it.skrape:skrapeit-jvm:2.0.0-rc.3`](../../examples/published-kmp/maven/pom.xml) |
| `import it.skrape.fetcher.AsyncFetcher` | Use the default [`it.skrape.fetcher.skrape`](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedImportsTest.kt) or pass `it.skrape.fetcher.HttpFetcher` |
| `import it.skrape.fetcher.BrowserFetcher` | Add `it.skrape:skrapeit-browser-htmlunit:2.0.0-rc.3` and import `it.skrape.browser.htmlunit.HtmlUnitBackend` |

Keep every module on the same [version](install.md).

For Java callers, replace `ParserKt.htmlDocument(html, StandardCharsets.UTF_8, false, baseUri)`
with [`ParserKt.htmlDocument(html, baseUri)`](../../examples/published-kmp/maven/ParseTitle.java).
The input is already a decoded string. For JavaScript, choose a [browser backend](#browser-rendering).

### Optional Markdown conversion after rc.3 (unreleased)

For [Markdown output](markdown.md), add `it.skrape:skrapeit-markdown` and import
`it.skrape.markdown.toMarkdown`. Existing parser and HTTP projects gain no mandatory
dependencies. The parser also adds `it.skrape.selects.forEachChildNode` for custom
traversal. `forEachChildNode(onText, onElement)` visits direct children in order,
skipping comments and raw script and style data.

### Read a file or stream on the JVM

Replace `htmlDocument(file, …)` and `htmlDocument(bytes, …)` with a call that
passes a decoded string. Keep file and stream I/O in your JVM code. Use the
source page's URL as `baseUri` so relative links still resolve after saving a page.

Save `<a href="next">Grüße</a>` as UTF-8 in `page.html` to run both examples.

```kotlin
import it.skrape.core.htmlDocument
import java.io.File
import java.io.InputStream

fun main() {
    val file = File("page.html")
    val baseUri = "https://example.org/news/index.html"
    val fromFile = htmlDocument(file.readText(Charsets.UTF_8), baseUri)

    val bytes: InputStream = file.inputStream()
    val html = bytes.bufferedReader(Charsets.UTF_8).use { it.readText() }
    val fromStream = htmlDocument(html, baseUri)

    for (page in listOf(fromFile, fromStream)) {
        val link = page.findSingle("a")
        check(link.text == "Grüße")
        check(link.absoluteUrl("href") == "https://example.org/news/next")
    }
}
```

`File.readText` closes the file it opens. The stream example takes ownership
of `bytes` and closes it with the reader, even if reading fails. If the caller
owns the stream, let the caller decode it and pass the string to the parser.
Choose the charset that matches the saved bytes. The
[JVM consumer test](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedMigrationTest.kt) runs both paths against staged artifacts.

### Replace direct Jsoup access

The shared parser no longer exposes `Doc.document`, `DomTreeElement.element`
or public constructors that wrap Jsoup nodes. Start with `htmlDocument` and
use the returned document and selected elements for read-only access.

| 1.x with Jsoup | 2.0 |
| --- | --- |
| `page.document.title()` | `page.titleText` |
| `page.document.select("a")` | `page.findAll("a")` |
| `link.element.attr("href")` | `link.attribute("href")` returns `null` for a missing attribute. |
| `link.element.absUrl("href")` | `link.absoluteUrl("href")` |
| `link.element.text()` and `link.element.outerHtml()` | `link.text` and `link.outerHtml` |

DOM mutation and passing live nodes to Jsoup extensions have no direct
replacement. Keep that work in Jsoup on the JVM. To read the result in
skrape{it}, parse the serialized HTML with the original base URI. This creates
an independent document.

## HTTP and extraction from 1.x

In 1.x, `skrape(HttpFetcher)` blocked and `skrape(AsyncFetcher)` suspended. A mutable
model with a no-argument constructor could be populated through reflection.

```kotlin
skrape(HttpFetcher) {
    request { url = pageUrl }
    extractIt<Story> { story -> story.title = htmlDocument { findFirst("h1").text } }
}
```

In 2.0 use [`skrapeBlocking`](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBlockingTest.kt) on a blocking JVM thread,
or call [`skrape`](../../examples/published-kmp/src/commonMain/kotlin/it/skrape/consumer/PublishedLibrary.kt)
from a suspending function. Return the model from the response block.

```kotlin
data class Article(val title: String, val author: String?)

suspend fun article(pageUrl: String): Article = skrape {
    request { url = pageUrl }
    response {
        htmlDocument {
            Article(findFirst("h1").text, findFirstOrNull(".author") { text })
        }
    }
}
```

The [fixture test](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt) counts one fetch per article,
including the anonymous article where `author` is null. A missing required heading throws
`ElementNotFoundException`.

On the JVM, a redirect can change relative links after migration. With the default HTTP
client, 1.2.1 could retain the requested URL as `baseUri`. In 2.0, a request to `/go`
redirected to `/news/article` resolves `href="story"` to `/news/story`. Read
[`headerValues("X-Trace")` and `cookies`](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBlockingTest.kt)
on the final response to keep repeated values. HTTP errors such as 404 still return a
response. Check `status.code` before selecting required content from an error page.

## DSL changes after rc1

These changes first shipped in `2.0.0-rc.2` and still apply to the release candidate.
The old signatures were removed without a deprecation period. Update imports, named
constructor arguments and custom fetchers, then recompile all consumers.

### Reading a response

| Earlier API | Current API |
| --- | --- |
| `responseBody`, `responseStatus` | `body`, `status`, including the names passed to `SkrapeResponse(…)` |
| `responseStatus.code`, `responseStatus.message` | `status.code`, `status.message`. The existing `status { code }` still works. |
| `httpHeader("N")`, `httpHeaderValues("N")` | `header("N")`, `headerValues("N")` use case-insensitive lookup. |
| `httpHeader("N") { this?.toInt() }` | `header("N")?.toInt()` returns the converted number. |
| `httpHeaders { size }`, `cookies { size }` | `headers.size`, `cookies.size` |

The removed block variants discarded their lambda's return value. To make an assertion and
pass the original value on, write `headers.apply { check(isNotEmpty()) }`. To read metadata
and parsed fields together, see [the mutable model example](#switch-to-extract).

### Selectors and assertions

| Earlier API | Current API |
| --- | --- |
| `customTag("x-author") { … }` | `"x-author" { … }` or `page.selection("x-author") { … }` |
| `customTag(tag, suffix) { … }` | `selection(tag + suffix) { … }` |
| `1()`, `1 { text }` | `findByIndex(1)`, `findByIndex(1) { text }`. Indices start at zero. |
| `regex()`, `regex { … }` | `findBySelectorMatching(regex)` with or without a block |
| `withClass = "story" and "featured"` | `withClass("story", "featured")`. Replace `CssClassName` with `String`. |
| `withAttributeKey = "hidden"`, `withAttributeKeys = keys` | `withAttribute("hidden")`, `keys.forEach { withAttribute(it) }` |
| `withAttribute = "lang" to "de"`, `withAttributes = pairs` | `withAttribute("lang", "de")`, `pairs.forEach { withAttribute(it.first, it.second) }` |
| `matches.isPresent`, `matches.isNotPresent` | `matches.isNotEmpty()`, `matches.isEmpty()` |
| `matches.toBePresentExactlyOnce`, `matches.toBePresentExactlyTwice` | `matches toBePresentTimes 1`, `matches toBePresentTimes 2` |
| `eachLink`, `eachImage` on a document, element or list | `links.distinct()`, `images.distinct()` |
| `matches.forEachLink { text, url -> … }` | `matches.links.forEach { link -> … }` with `link.text` and `link.url` |
| `matches.forEachImage { alt, url -> … }` | `matches.images.forEach { image -> … }` with `image.altText` and `image.url` |

Remove imports of `and` and `customTag`. Import `it.skrape.matchers.toBePresentTimes` for
counts and `it.skrape.selects.links` or `it.skrape.selects.images` for lists. Repeated filters
now accumulate. If two branches used to overwrite the same property, decide which value
to use before calling the filter. Pass one class per argument. See [dynamic filters](extractors.md#choose-a-selector-style).

### Requests and browser actions

- Replace `proxy(gateway)` with `proxyConfig = gateway` and `proxyProfile("de")` with
  `proxyProfile = "de"`. The string shorthand and `proxy { … }` builder still work.
- Keep `"key" to value`. Pass a string for each header, even for counts. Unsupported header,
  JSON and form values now throw `IllegalArgumentException` naming the field. Literal `null`
  writes JSON null, form text `null` or a query flag according to the surrounding builder.
- Browser `response` used to replay the actions on each call. Now `response` and `extract`
  share one render per `skrape(backend)`, including a failed or cancelled attempt. To reload
  deliberately, call `render()`. This repeats all actions, including clicks. For a different
  request, start a new block. HTTP keeps `scrape()` for explicit retries.
- On JVM and Android the default HTTP client no longer replays a mutation after
  a disconnect or a 503 with an immediate retry hint. Check the server-side
  outcome before calling `scrape()` again. Injected clients own their retry policy.
- Import `it.skrape.browser.extract` to read rendered HTML with `extract(readArticle)`.
  [The browser walkthrough](extractors.md#render-a-page) shows how to share an extractor across sources.

## Switch to extract

The [extractor guide](extractors.md) uses the release candidate.
The factory overload of `extractIt` was removed without a deprecation period.
This is a source and binary break. Update the imports and recompile code that used it.
Both rc.1 and rc.2 support `response { htmlDocument { … } }`.

| Earlier code | Current replacement |
| --- | --- |
| 1.x `extractIt<Story> { … }` or rc.1 `extractIt({ Story() }) { … }` | Return a value from `extract { … }`. For HTTP metadata use `response { … }`. |
| Preview `extractIt(readArticle)` or `extractIt { … }` | Import `it.skrape.fetcher.extract` for a configured scraper and call `extract(readArticle)` or `extract { … }`. |
| Preview `page.extractIt(readArticle)` | Import `it.skrape.core.extract` and call `page.extract(readArticle)`. The same import works on elements. |

### Return a value from the document

The block receives a parsed document. Return the constructed object directly. Both `extract`
and `response` use the same request. The main `skrapeit` artifact supplies the HTTP extension.
For local HTML or XML, `skrapeit-html-parser` is enough.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.extract
import it.skrape.fetcher.skrape

data class Article(val title: String, val author: String?)

val readArticle = extractor {
    Article("h1" { text }, ".author" { textOrNull })
}

fun parseArticle(html: String): Article = htmlDocument(html).extract(readArticle)

suspend fun fetchArticle(pageUrl: String): Article = skrape {
    request { url = pageUrl }
    extract(readArticle)
}
```

For a single field, use `extract { "h1" { text } }` in the request above.
For a simple GET, `skrape(pageUrl, readArticle)` remains available. The `extractor`
function and `Extractor<T>` type keep their names.

### Keep HTTP metadata or an existing mutable model

The old factory callback received a `SkrapeResponse`. If you need the status, headers
or raw body, keep that receiver with `response`. Construct and return the model yourself.
The example uses the new `status` property. Use `status { code }` to support rc.1 as well.

```kotlin
import it.skrape.core.htmlDocument
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

class Story {
    var status: Int = 0
    var title: String = ""
}

suspend fun fetchStory(pageUrl: String): Story = skrape {
    request { url = pageUrl }
    response {
        Story().also { story ->
            story.status = status.code
            story.title = htmlDocument { findFirst("h1").text }
        }
    }
}
```

## Proxy configuration

On JVM and Android, set `proxy = "http://localhost:8080"` inside `request`. For an
authenticated gateway, use `proxy { … }` or share an immutable `proxyConfig` between
HTTP and browser requests as in the [JVM consumer](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserTest.kt).
Supply the proxy login and password in their own fields. Keep custom TLS and proxy
settings on the client when using `HttpFetcher.withClient(client)`.

Check the [support matrix](../decisions/0003-request-proxies.md#backend-support) for
your browser and platform. Upgrade both ends of a remote connection before using
`proxyProfile`. Existing jobs without a profile keep the original wire format.
Recompile consumers of earlier 2.0 snapshots because public request constructors
and generated `copy` signatures changed.

## Selectors, attributes and assertions

`withAttribute("data-id", "A")` now matches only `A`. RC.2 could also match
`a` depending on how the value was quoted. If you need the earlier
case-insensitive comparison, use raw CSS such as `findAll("i[data-id=A]")`.
The CSS shown by `toCssSelector` remains a readable description. Reuse the
DSL filter itself when exact case matters.

In 1.x a document-wide setting controlled misses. Missing and empty attributes both read as `""`.

```kotlin
val page = htmlDocument(html)
page.relaxed = true
val author = page.findFirst(".author").text
val alt = page.findFirst("img").attribute("alt")
val found = page.findFirst("h1").isPresent
```

In 2.0 choose per field. Import `toBePresent` and `toBeNotPresent` from `it.skrape.matchers`.

```kotlin
val page = htmlDocument(html)
val author = page.findFirstOrNull(".author")?.text.orEmpty()
val alt = page.findFirst("img").attribute("alt")
val heading = page.findFirstOrNull("h1").toBePresent
page.findAll(".error").toBeNotPresent
```

[Run the parser cases](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt). They check the absent selector,
an image with no `alt` (null) and one with `alt=""` (empty string).
Use `attribute("alt").orEmpty()` to restore the previous fallback.

`"h1" { text }` reads the first match. Existing `findAll { text }` still joins
the list's text. If you have custom extensions on `CssSelector` with the same names
as the new members, check their call sites when recompiling. Member functions take precedence.

## Links and images

In 1.x, `val byText: Map<String, String> = page.eachLink` and
`val byAlt: Map<String, String> = page.eachImage` kept a single URL per label.
The [2.0 example](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt) uses the same label three times.

| Input order | Keep every occurrence | Keep distinct pairs |
| --- | --- | --- |
| Read → /1, Read → /2, Read → /1 | `page.links.map { it.url }` gives `[/1, /2, /1]` | `page.links.distinct().map { it.url }` gives `[/1, /2]` |
| Logo → a.png, Logo → b.png, Logo → a.png | `page.images.size` is 3 | `page.images.distinct().size` is 2 |

Use `page.links.associate { it.text to it.url }` only when the last URL for each label should win.

## Browser rendering

To [read one JavaScript result](browser.md#read-a-javascript-value-with-its-page)
after rc.3, import `it.skrape.browser.evaluate` and pass a plan to direct Chromium
CDP. The `javascript` action keeps discarding its result. Existing backends need
no changes. Implement `BrowserEvaluator` only for explicit trusted evaluation
support. Remote operators must configure a separate result handler.

After rc.3, import `it.skrape.browser.plan` and `it.skrape.browser.render`
to [wait for a value inside an existing element](browser.md#wait-for-a-new-price-in-an-existing-element).
On the JVM, opt into `it.skrape.browser.dom.withConditions` for the bundled DOM
worker. The original `actions` builder, CSS waits, sealed step types and
Remote v1/v2 requests still work unchanged.

For [form controls, scrolling and hover](browser.md#select-a-size-and-open-a-delivery-menu),
use a plan with direct Chromium CDP. Existing `BrowserPlanExecutor` implementations
need no changes. Implement `BrowserControlExecutor` and declare the exact identifiers
in `supportedControls` only when your engine implements their semantics. A backend
that supports clicks or JavaScript gains no control capabilities automatically.

To [observe a click](browser.md#wait-for-navigation-or-a-response-after-one-click)
after rc.3, replace the plan's `click` with `waitForNavigation` or
`waitForResponse` on direct Chromium CDP. Each call includes the click.
Existing plans and Remote protocols are unchanged. Custom backends can opt
in through `BrowserObservationExecutor.supportedObservations`.

The JVM constructor `CdpBackend(executable)` still selects Chromium. To try the
[Blood Browser preview](../../browser/cdp/README.md#try-a-supplied-blood-browser-executable)
in the development build after rc.3, pass a verified local executable to
`CdpBackend.blood(executable)` for that job. Do not rely on SOCKS5 in this mode.
Return to the existing constructor with your Chromium path to switch back.

To opt into [managed installation on Linux ARM64](../../browser/blood/README.md),
add `it.skrape:skrapeit-browser-blood` in the matching snapshot and select
`BloodBrowserBackend()` for that job. The first valid render or `prepare()`
can download an executable. Existing direct CDP calls keep using your supplied file.

Existing JVM sessions need no source changes. The [desktop Native preview](../decisions/0007-native-dom-worker.md)
adds an explicit worker argument on its own targets and keeps the release artifacts unchanged.
Pass `HttpFetcher::fetch` and a destination predicate to the
[online Native factory](../decisions/0008-native-online.md). The separate
desktop rehearsal also offers `DomOnlineSession` for incremental snapshots.
Its constructor requires a worker, URL, transport and destination predicate.
Existing `DomPageSession` calls stay offline and need no changes.
The staged desktop extensions `fillForEnter(id, value)` and
`pressEnter(control)` in `it.skrape.browser.dom` pair input and a later
keypress on the same live control. Pass the bare ID. A changed target
fails the exchange. Use a matching staged worker. Existing `press(Key.Enter)`
still addresses whichever control has focus.

To [collect an attachment](browser.md#collect-an-attachment-after-one-click)
with the development build, import `it.skrape.browser.cdp.download` and
specify a `DownloadTarget`. This is a separate, local Chromium call.
Existing `render` calls and Remote protocol versions are unchanged.

For script-driven extraction on Apple Silicon and Linux JVMs, the optional
[DOM backend](../../browser/dom/README.md) bundles its own JavaScript engine.
Add `it.skrape:skrapeit-browser-dom`, import `it.skrape.browser.dom.domBrowser`
and call `skrape(domBrowser()) { … }`. Existing actions and extraction use the same
DSL. Actions can reach open shadow roots. Extraction sees the light DOM snapshot.

Existing JVM calls keep the standard 500 ms per evaluation and 64 MiB QuickJS heap.
To opt in to [higher limits](../../browser/dom/reference.md#execution-profiles),
import `it.skrape.browser.dom.DomResourceProfile` and pass
`profile = DomResourceProfile.EXTENDED` to `domBrowser` or `BundledRenderer`.
The backend never repeats a navigation or action to change profiles.

The development build after 2.0.0-rc.3 also supports [one-call measurements](browser.md#measure-a-render-before-skipping-resources).
Import `it.skrape.browser.dom.renderWithProfile` on the JVM and read the returned
`snapshot`. Existing `render` calls keep their protocol and limits. Resource
skipping is opt-in. Clear a selection with `withSkippedResources(emptySet())`
before recording a complete fixture.

Existing calls keep the same-origin resource policy. For pages that load scripts
from a CDN or read a separate API, import `it.skrape.browser.dom.ResourcePolicy`
and opt in with `domBrowser(resourcePolicy = ResourcePolicy.BROWSER)`. For an
injected backend use `backend.withResourcePolicy(ResourcePolicy.BROWSER)`.
The new policy checks CORS for reads and modules, applies document CSP in the
bundled renderer and allows cross-origin navigation within `allowUrl`. The legacy
`allowExternalResource` grant applies only to the default mode. Review the
[supported policies and limits](../../browser/dom/reference.md#browser-resource-policy)
before migrating a feed.

Use `ResourcePolicy.BROWSER_WITH_REQUESTS` only for trusted pages that may issue
writes or authenticated requests. Custom transports must support single-hop
OPTIONS requests for CORS preflights. Update exhaustive `when` expressions over
`it.skrape.fetcher.Method` to handle the new `OPTIONS` value. The default policy
and the GET-only `BROWSER` policy never initiate preflights.

JVM layout, preview and animation APIs can evolve between releases. Put
`@OptIn(it.skrape.browser.dom.ExperimentalDomBrowserApi::class)` on functions that
inspect layout, capture styles or drive frames. Ordinary `domBrowser()` scraping,
`DomPageSession(...).snapshot()` and `renderWithTrace` need no opt-in.

For interactive previews of supplied HTML on a supported JVM, the optional
[DomPageSession](../../browser/dom/reference.md#interact-with-an-offline-page) retains one offline
document between calls. Wrap it in `use`. Each `snapshot { ... }` runs only the supplied
actions. On JVM, `page.inspect()` includes a bounded layout for the current
document. `DomPageSession.measureHtml(html)` measures a saved document with scripts
disabled. JVM previews can opt into `page.preview()` or the
`it.skrape.browser.dom.renderWithPreview` extension for computed styles and text
runs indexed by the same frame's boxes. Check `truncated` before using them.
The HTTP variant includes sensitive response data. Submit buttons now run
the form's submit handler and can navigate via GET. Mark non-submitting
buttons with `type="button"` or cancel the event with `preventDefault()`.

For a caller-driven clock, opt into
[`DomPageSession.animated(html, read)`](../../browser/dom/reference.md#drive-an-animation-from-a-display-clock).
Start with a snapshot or preview and pass elapsed milliseconds to `animationFrame`.
The supplied expression executes after each tick. Use trusted code and treat
the returned string as untrusted. Ordinary sessions still advance timers automatically.
Existing `domBrowser()` calls continue to create a fresh document for each render.

The layout now uses an 8-pixel default body margin, heading and paragraph margins,
and font-relative lengths. Set `body { margin: 0 }` in test documents that need the full
viewport width. Adjacent vertical block margins may collapse. Check exact coordinate
assertions when upgrading from an earlier development snapshot. Simple grids now use
row-major placement for fixed, percentage and fractional columns. For example,
`grid-template-columns: repeat(2, 1fr); grid-auto-rows: 40px` places two cells per row.
Single-line flex containers now distribute positive free space and can center
or align items. Check measurements of nested grids inside growing flex items.
See the [layout limits](../../browser/dom/reference.md#styles-and-geometry) for the supported subset.

The bundled worker uses QuickJS-NG on all supported platforms. If you compiled against
a development snapshot that exposed `ScriptEngine`, remove the `engine` argument from
`domBrowser()` or `BundledRenderer()` and recompile. For example, use
`domBrowser(parallelism = 4)`. The macOS worker uses the same WASM subset as Linux.

For WebAssembly and opaque binary downloads, the HTTP fetcher preserves the original
bytes of `application/wasm` and `application/octet-stream` responses in `SkrapeResponse.binaryBody`.
Text responses still use `body` and return null for `binaryBody`. Custom transports can use
`SkrapeResponse.binary(binaryBody = bytes, …)`. The original text constructor remains
unambiguous for `::SkrapeResponse` references. The DOM trace also exposes these bytes.
Earlier snapshots of the bundled DOM backend reported every successful script GET
as 200 at the requested URL. Scripts using `fetch` or `XMLHttpRequest` now see the
final 2xx status and URL. Check branches that test for 200 or depend on a redirect.
The same resource policy applies at each hop.

For per-request diagnostics, call [`renderWithTrace`](../../browser/dom/reference.md#inspect-a-render)
on the backend. Treat the captured response bodies and URLs as sensitive data.
Existing renders and traces keep their behavior. The optional
[`DomBackend.record`](../../browser/dom/reference.md#record-a-public-fixture)
performs a separate render and returns an in-memory manifest. By default it
omits all URLs, headers and bodies. Use a public source ID and explicitly
approve each response you intend to retain.

Development builds after rc.3 add [`DomBackend.replay(request, recording)`](../../browser/dom/reference.md#replay-a-trusted-fixture).
This opt-in path runs recorded scripts in a new session. Keep the original URL
and resource policy, use only CSS waits and pass a complete public recording.
Ordinary renders, traces and CLI snapshot replay keep their existing behavior.

Replace `skrape(BrowserFetcher) { … }` with the [JVM HtmlUnit example](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserTest.kt).
The browser DSL has its own `it.skrape.browser.skrapeBlocking` and `it.skrape.browser.htmlDocument` imports.

```kotlin
import kotlin.time.Duration.Companion.seconds

val title = skrapeBlocking(HtmlUnitBackend()) {
    request {
        url = pageUrl
        timeout = 15.seconds
        actions { javascript("document.title += ' rendered'") }
    }
    response { htmlDocument { titleText } }
}
```

For shared code, the [Remote example](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedRemoteTest.kt) sends actions
to a local fixture. Check [backend capabilities](browser.md#choose-a-browser-before-rendering)
before relying on individual actions or navigation metadata.

For an optional file with the same HTML, import `it.skrape.browser.cdp.capture`
and `it.skrape.browser.cdp.CaptureFormat` in the JVM development build after
rc.3. Use [one capture call](../../browser/cdp/README.md#capture-an-invoice-after-one-purchase)
in place of `render(plan)`. Existing `BrowserSnapshot` signatures, ordinary
HTML responses and Remote protocols are unchanged.

## Earlier snapshot imports

| Earlier snapshot | 2.0 Kotlin API |
| --- | --- |
| Engine-specific exceptions | [Catch the typed failures](fetch.md#handling-failures) for transport errors, timeouts and invalid CSS. |
| Direct construction of `Scraper` or access to `Scraper.fetcher` | Pass the fetcher to `skrape(fetcher) { … }`. Keep your own reference to the fetcher. |
| Direct `CssSelector` construction or `CssSelector.doc` | Keep a reference to the document and create a scoped selector with `selection("article") { … }`. |
| Constructing or copying request builders | Use `url { queryParam { … } }` and `body { json { … } }` in a request. Use `Request.copy()` to retain the encoded request. |
| Destructuring or comparing `UrlBuilder` instances | Read `protocol`, `host`, `port`, `path` and `fragment` directly. Builders now use identity equality. Compare the rendered URLs for value equality. |
| `generalAssertion` or `statusAssertion` | Use the typed matchers, or raise `AssertionError` in your own matcher. |
| Integer `Request.timeout` and `BrowserRequest.timeoutMillis` | Use [`timeout = 5.seconds`](fetch.md#request-timeouts) or `timeout = value.milliseconds` for either request. Use `maxTimeout` on `RemoteRenderer`. |
| `it.skrape.fetcher.Result` | `it.skrape.fetcher.SkrapeResponse`. Use Kotlin's `Result<SkrapeResponse>` to represent success or failure. |
| `it.skrape.fetcher.NonBlockingFetcher<T>` | Implement `it.skrape.fetcher.Fetcher<T>` with a suspending `fetch` function and a fresh request builder. |
| `it.skrape.fetcher.AsyncFetcher` | `it.skrape.fetcher.HttpFetcher` in `skrapeit-fetcher-async`. Its calls suspend, including when a client is supplied. |
| `it.skrape.fetcher.ContentType` | Use `SkrapeResponse.contentType` for the [parsed media type](fetch.md#redirects-and-headers) or `header("Content-Type")` for the original value. Both return `String?`. |
| `it.skrape.matchers.ContentTypes` | Import `it.skrape.matchers.ContentType` for typed checks such as `contentType toBe ContentType.TEXT_HTML`. |

## Run the examples

Follow the [staging and fixture instructions](../../examples/README.md#test-a-local-publication).
With the fixture running, execute `./gradlew -p examples/published-kmp jvmTest` from the
repository root. This includes the JVM-only blocking and HtmlUnit examples. The shared
examples also run on Android host, iOS simulator, Node.js and Chrome.
