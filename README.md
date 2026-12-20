<img width="108" align="right" src="skrape.png" alt="skrape{it}"/>

# skrape{it} — Web scraping in Kotlin

**Turn HTML into Kotlin objects.** Parse a string, fetch a URL or click through a JavaScript page
with `domBrowser`, our headless browser. The same Kotlin Multiplatform DSL works in your scraper
and your tests.

[Try it online](https://skrape.it/#extractors) · [Run the example](docs/2.0/README.md) · [Packages and targets](#packages-and-targets) · [Docs](https://docs.skrape.it/) · [Cloud](https://cloud.skrape.it/) · [1.x archive](https://github.com/skrapeit/skrapeit-docs)

```kotlin
import it.skrape.fetcher.skrape

suspend fun main() {
    val headlines = skrape("https://news.ycombinator.com/") {
        ".titleline > a" { eachText }
    }
    headlines.take(5).forEach(::println)
}
```

## Packages and targets

**2.0.0-SNAPSHOT** · Group `it.skrape` · [Gradle and Maven setup](docs/2.0/install.md)

| Gradle artifact | What you get | Targets |
| --- | --- | --- |
| [`skrapeit`](docs/2.0/fetch.md) | Parser, HTTP, extractors and assertions in one dependency | JVM, Android, iOS, JS |
| [`skrapeit-html-parser`](html-parser/README.md) | HTML recovery, XML, CSS and extractors. Only Kotlin and `skrapeit-dsl` at runtime | [17 targets](html-parser/README.md#platforms) including Wasm, Linux, Windows and Apple platforms |
| [`skrapeit-browser`](docs/2.0/browser.md) | Shared actions and snapshots. Supply your own `BrowserBackend` or choose an adapter below | JVM, Android, iOS, JS |
| [`skrapeit-browser-dom`](browser/dom/README.md) | Our parser and QuickJS-NG in an isolated worker. No browser download | JVM on Linux x64/ARM64 and Apple Silicon. Shared API on Android, iOS, JS |
| [`skrapeit-browser-remote`](browser/remote/README.md) | Run actions on your server or in Cloud, extract locally | JVM, Android, iOS, JS |
| [`skrapeit-browser-webview`](browser/webview/README.md) | Render inside a mobile app | Android and iOS engines. Shared API on JVM and JS |
| [Other browser adapters](docs/2.0/browser.md) | Playwright, CDP, HtmlUnit, Lightpanda, Moli | JVM |
| [Test integrations](docs/2.0/testing.md) | `skrapeit-extension-ktor` and `skrapeit-extension-mock-mvc` | JVM |

[All 18 artifacts and exact KMP targets](docs/2.0/install.md#packages-and-targets) · [Choose an engine](docs/2.0/browser.md)

## Installation

Add Maven Central and the Sonatype snapshot repository. Use the same version for every module.

```kotlin
repositories {
    mavenCentral()
    maven("https://central.sonatype.com/repository/maven-snapshots/") {
        mavenContent { snapshotsOnly() }
        content { includeGroup("it.skrape") }
    }
}

dependencies {
    implementation("it.skrape:skrapeit:2.0.0-SNAPSHOT")
}
```

For KMP, put `implementation` in `commonMain.dependencies`. For a JVM project with Gradle 9.9.4
and JDK 17, [download the example](https://skrape.it/hacker-news.zip), unzip it and run `gradle run`.
From this checkout use `./gradlew -p docs/2.0/quickstart run`. Add `--args=sample` to use saved HTML.

## Keep the right link with each headline

Hacker News puts two links next to each other. The first opens the story. The second filters
by site and may be absent. Read each headline in its own scope.

```kotlin
import it.skrape.core.extractor
import it.skrape.fetcher.skrape
import it.skrape.selects.html5.a

data class Story(val title: String, val url: String, val site: String?)

val story = extractor {
    Story(
        title = a { text },
        url = a { absoluteUrl("href") },
        site = ".sitestr" { textOrNull },
    )
}

val frontPage = extractor { ".titleline" { each(story) } }

suspend fun main() {
    skrape("https://news.ycombinator.com/", frontPage).take(5).forEach(::println)
}
```

Use `htmlDocument(html, baseUri).extract(frontPage)` in a test. Use `extract(frontPage)` after a
configured HTTP request or browser action. [See the HTML, imports and expected results](docs/2.0/extractors.md).

## When the page needs JavaScript

A cinema updates its schedule after a click. Wait for tomorrow’s list, then skip sold-out shows.
Add `it.skrape:skrapeit-browser-dom:2.0.0-SNAPSHOT` on a [supported JVM host](browser/dom/README.md).

```kotlin
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.extract
import it.skrape.browser.skrape
import it.skrape.selects.html5.time

val browser = domBrowser()

suspend fun tomorrow(listing: String) = skrape(browser) {
    request {
        url = listing
        actions {
            click("#tomorrow")
            waitFor("#shows[data-day=tomorrow]")
        }
    }
    extract { "#shows li:not(.sold-out)" { time { eachText } } }
}
```

[Run the cinema test](browser/dom/README.md) · [Use Chromium for layout and graphics](browser/playwright/README.md)

## Bring your own client or run on a schedule

Keep your Ktor client with `HttpFetcher.withClient(client)`, implement `Fetcher<T>` for another
transport, or plug in a renderer with `BrowserBackend`. [Extend the DSL](docs/2.0/custom.md)
from your own module.

The [MIT library](LICENSE) runs locally without an account. [skrape{it} Cloud](https://docs.skrape.it/cloud)
can render a page for your Kotlin app or run the entire extraction on a schedule.
[Private JSON feeds](https://docs.skrape.it/feeds) serve the last successful result between refreshes.

[Migration](docs/2.0/migration.md) · [Examples](examples/README.md) · [Agent Skill](skills/skrapeit/SKILL.md) · [Contribute](CONTRIBUTE.md) · [Discussions](https://github.com/skrapeit/skrape.it/discussions) · [Slack](https://kotlinlang.slack.com/archives/CSPDWD4R4) · [Sponsor](https://www.paypal.me/skrapeit)
