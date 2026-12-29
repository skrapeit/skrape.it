<img width="108" align="right" src="skrape.png" alt="skrape{it}"/>

# skrape{it} — Web scraping in Kotlin

**Turn websites into data.** Build a news feed, watch a price or find tomorrow’s cinema
showings. Describe what you want to keep in Kotlin and get back values your app can use.

**Need JavaScript? Add [skrape{it} Browser](browser/dom/README.md).** One dependency brings
its own headless browser to [supported Linux and macOS JVM hosts](browser/dom/README.md#supported-hosts).
Run scripts and click through pages locally. No Chromium install, driver, first-run browser download or remote service required.
[Try the cinema project](docs/2.0/recipes/javascript.md).

[Try it online](https://skrape.it/#extractors) · [Recipes](docs/2.0/recipes.md) · [Packages and targets](#packages-and-targets) · [Docs](https://docs.skrape.it/) · [Cloud](https://cloud.skrape.it/) · [1.x archive](https://github.com/skrapeit/skrapeit-docs)

Read the first five headlines from Hacker News. The `>` skips the extra link next to each story.

```kotlin
import it.skrape.fetcher.skrape

suspend fun main() {
    val headlines = skrape("https://news.ycombinator.com/") {
        ".titleline > a" { eachText }
    }
    headlines.take(5).forEach(::println)
}
```

[Run the example](docs/2.0/README.md) · [New to web scraping?](docs/2.0/basics.md)

## How it works

```mermaid
flowchart LR
    A["Saved HTML"] --> P["HTML parser"]
    B["HTTP request"] --> P
    C["skrape{it} Browser"] --> P
    P --> D["Your selectors"]
    D --> E["Kotlin objects"]
    D --> F["Test assertions"]
```

- **Parse** saved pages locally. Turn repeated elements into [typed Kotlin objects](docs/2.0/extractors.md).
- **Browse** a live site. [Click through a schedule](docs/2.0/recipes/javascript.md) with skrape{it} Browser. For pages that need Chromium’s layout, use [Playwright or direct CDP](docs/2.0/browser.md) with the same extractor.
- **Automate** refreshes with [skrape{it} Cloud](docs/2.0/recipes/feedapi.md). Serve the latest successful result as JSON or [let an AI assistant read it](docs/2.0/recipes/aidata.md).

Kotlin Multiplatform lets your [Android and iOS apps](docs/2.0/recipes/mobile.md) and server
share the same rules and tests. When the page changes, fix the mapping in one place.

[Explore the architecture](docs/2.0/architecture.md) · [Find familiar tools](docs/2.0/architecture.md#if-you-already-use-other-tools)

## Packages and targets

[**2.0.0-rc.3**](docs/releases/2.0.0.md) · Group `it.skrape` · [Gradle and Maven setup](docs/2.0/install.md)

| Gradle artifact | What you get | Targets |
| --- | --- | --- |
| [`skrapeit`](docs/2.0/fetch.md) | Parser, HTTP, extractors and assertions in one dependency | JVM, Android, iOS, JS |
| [`skrapeit-html-parser`](html-parser/README.md) | HTML recovery, XML, CSS and extractors. Only Kotlin and `skrapeit-dsl` at runtime | [17 targets](html-parser/README.md#platforms) including Wasm, Linux, Windows and Apple platforms |
| [`skrapeit-browser`](docs/2.0/browser.md) | Shared actions and snapshots. Supply your own `BrowserBackend` or choose an adapter below | JVM, Android, iOS, JS |
| [`skrapeit-browser-dom`](browser/dom/README.md) | skrape{it} Browser ships inside the JVM artifact and runs in an isolated local process | JVM on glibc Linux x64/ARM64 and macOS 14+ ARM64. Shared API on Android, iOS, JS |
| [`skrapeit-browser-remote`](browser/remote/README.md) | Run actions on your server or in Cloud, extract locally | JVM, Android, iOS, JS |
| [`skrapeit-browser-webview`](browser/webview/README.md) | Render inside a mobile app | Android and iOS engines. Shared API on JVM and JS |
| [Other browser adapters](docs/2.0/browser.md) | Playwright, CDP, HtmlUnit, Lightpanda, Moli | JVM |
| [Test integrations](docs/2.0/testing.md) | `skrapeit-extension-ktor` and `skrapeit-extension-mock-mvc` | JVM |

[All 18 artifacts and exact KMP targets](docs/2.0/install.md#packages-and-targets) · [Choose an engine](docs/2.0/browser.md)

## Installation

Use the same version for every module. The examples target the upcoming release candidate.
Until it reaches Maven Central, [use the staged repository](docs/2.0/install.md#test-a-local-candidate).

```kotlin
repositories {
    mavenCentral()
}

dependencies {
    implementation("it.skrape:skrapeit:2.0.0-rc.3")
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

## What will you build?

[Click through a cinema schedule](docs/2.0/recipes/javascript.md) · [Track a price](docs/2.0/recipes/prices.md) · [Combine job boards](docs/2.0/recipes/jobs.md) · [Test an HTML response](docs/2.0/recipes/webtests.md)

## Bring your own client or browser

Keep your Ktor client with `HttpFetcher.withClient(client)`, implement `Fetcher<T>` for another
transport, or plug in a renderer with `BrowserBackend`. [Extend the DSL](docs/2.0/custom.md)
from your own module.

The [MIT library](LICENSE) runs locally without an account. You can also [host your own browser](browser/remote/README.md) or [use Cloud for rendering](https://docs.skrape.it/cloud#render-with-kotlin).

For shell and agent workflows, [build the CLI](cli/README.md), try the
[four-shop comparison](cli/examples/four-shops/README.md) or follow the
[CLI roadmap](docs/cli/roadmap.md). Public downloads are still in preparation.

[Migration](docs/2.0/migration.md) · [Examples](examples/README.md) · [Agent Skill](skills/skrapeit/SKILL.md) · [Roadmap](docs/roadmap/README.md) · [Contribute](CONTRIBUTE.md) · [Discussions](https://github.com/skrapeit/skrape.it/discussions) · [Slack](https://kotlinlang.slack.com/archives/CSPDWD4R4) · [Sponsor](https://www.paypal.me/skrapeit)
