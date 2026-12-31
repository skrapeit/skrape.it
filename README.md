<img width="96" align="right" src="skrape.png" alt="skrape{it}"/>

# skrape{it}

Extract structured data from HTML in Kotlin, a shell or an AI agent.
Read a saved document or an HTTP response directly. When a page needs
JavaScript, use **domBrowser** or supply a snapshot from your browser.

| Use | Start here |
| --- | --- |
| Kotlin Multiplatform | [Install](docs/2.0/install.md) · [Kotlin DSL](docs/2.0/dsl.md) · [Typed extractors](docs/2.0/extractors.md) · [Test an HTML response](docs/2.0/recipes/webtests.md) |
| Native CLI | [Get started](docs/cli/README.md) · [Command reference](cli/README.md) |
| Local MCP server | [Connect an agent](docs/cli/local-mcp.md) · [Extraction skill](skills/skrape-cli/SKILL.md) |
| Interactive pages | [Run a DOM plan](docs/cli/browser.md) · [Keep several pages open](cli/dom/session.md) |

The [Kotlin 2.0 guides](docs/2.0/architecture.md) use [RC.3 on Maven Central](https://central.sonatype.com/artifact/it.skrape/skrapeit/2.0.0-rc.3).
The [CLI 0.2.0 Developer Preview](https://github.com/skrapeit/skrape.it/releases/tag/cli-v0.2.0)
includes HTTP, domBrowser, sessions and local MCP. Install it on Apple Silicon
or glibc Linux x64 with Homebrew, or [download the Linux archive](docs/cli/distribution.md#linux-archive).
No JVM, browser or account is required.

```sh
brew install skrape-it/tap/skrape
skrape capabilities --require session
```

## Pick the phone price, skip the accessory

```sh
printf '%s' '<aside class="now">9.99</aside><main data-offer="phone"><b class="now">499.00</b></main>' |
  skrape extract - --css 'main[data-offer=phone] .now' --one
```

The result contains `{"value":"499.00"}`. If two prices match, the command
reports the conflict. [Compare Kotlin, CLI and MCP on one offer](docs/2.0/clients.md).

In Kotlin the same rule works on a saved document and a fetched page.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape

val phonePrice = extractor { findSingle("main[data-offer=phone] .now") { text } }

fun fromFile(html: String) = htmlDocument(html).extract(phonePrice)
suspend fun fromWebsite(url: String) = skrape(url, phonePrice)
```

## When does a browser help?

The [standalone parser](html-parser/README.md) reads HTML and XML.
[domBrowser](browser/dom/README.md) executes supported JavaScript in an
isolated worker. It can click, fill and wait for a specific change. A cinema
page might already show screenings, so check the selected day too.

```kotlin
val tomorrow = page.snapshot {
    click("#tomorrow")
    waitFor("#shows[data-day=tomorrow]")
}
```

[Run the cinema example](docs/2.0/recipes/javascript.md). When a page
depends on layout, graphics or broader browser APIs, use
[Chromium](docs/2.0/browser.md#when-to-use-chromium).
Already have a rendered tab? [Pass a capture](cli/handoff/README.md).

[Docs](https://docs.skrape.it/) · [Examples](examples/README.md) · [Architecture](docs/2.0/architecture.md) · [Migration and 1.x archive](docs/2.0/migration.md) · [Contribute](CONTRIBUTE.md) · [MIT](LICENSE) · [Discussions](https://github.com/skrapeit/skrape.it/discussions) · [Sponsor](https://www.paypal.me/skrapeit)
