# Migrate from 1.x to 2.0

The old snippets follow the [1.2.1 API](https://github.com/skrapeit/skrape.it/tree/1.2.1).
Run the replacements in the [independent consumer](../../examples/published-kmp/README.md).
It resolves the published coordinates and serves its HTTP pages locally.

## Dependencies and imports

| 1.x | 2.0 |
| --- | --- |
| Gradle `implementation("it.skrape:skrapeit:1.2.1")` | [`implementation("it.skrape:skrapeit:2.0.0-rc.1")`](../../examples/published-kmp/build.gradle.kts) in `commonMain` or the JVM dependencies |
| Maven `it.skrape:skrapeit:1.2.1` | [`it.skrape:skrapeit-jvm:2.0.0-rc.1`](../../examples/published-kmp/maven/pom.xml) |
| `import it.skrape.fetcher.AsyncFetcher` | Use the default [`it.skrape.fetcher.skrape`](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedImportsTest.kt) or pass `it.skrape.fetcher.HttpFetcher` |
| `import it.skrape.fetcher.BrowserFetcher` | Add `it.skrape:skrapeit-browser-htmlunit:2.0.0-rc.1` and import `it.skrape.browser.htmlunit.HtmlUnitBackend` |

Use the same release candidate version for every module. See the [installation guide](README.md#install).

## HTTP and extraction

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
`ElementNotFoundException`. To keep a mutable model, use `extractIt({ Story() }) { story -> … }`.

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

## Links and images

In 1.x, `val byText: Map<String, String> = page.eachLink` and
`val byAlt: Map<String, String> = page.eachImage` kept a single URL per label.
The [2.0 example](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedLibraryTest.kt) uses the same label three times.

| Input order | Keep every occurrence | Keep distinct pairs |
| --- | --- | --- |
| Read → /1, Read → /2, Read → /1 | `page.links.map { it.url }` gives `[/1, /2, /1]` | `page.eachLink.map { it.url }` gives `[/1, /2]` |
| Logo → a.png, Logo → b.png, Logo → a.png | `page.images.size` is 3 | `page.eachImage.size` is 2 |

Use `page.links.associate { it.text to it.url }` only when the last URL for each label should win.

## Browser rendering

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
to a local fixture. Check [backend capabilities](../../README.md#choose-a-browser-before-rendering)
before relying on individual actions or navigation metadata.

## Run the examples

Follow the [staging and fixture instructions](../../examples/README.md#test-a-local-publication).
With the fixture running, execute `./gradlew -p examples/published-kmp jvmTest` from the
repository root. This includes the JVM-only blocking and HtmlUnit examples. The shared
examples also run on Android host, iOS simulator, Node.js and Chrome.
