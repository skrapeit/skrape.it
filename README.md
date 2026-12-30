<img width="108" align="right" src="skrape.png" alt="skrape{it}"/>

# skrape{it}

**Extract data from HTML in Kotlin, in a shell or through an AI agent.**
Start with a saved page or an HTTP response. If the price appears only after
you select a variant, run the interaction in the bundled **domBrowser**.
Keep the page and your extraction rule to reproduce the result offline.

| I want to… | Start here |
| --- | --- |
| Return typed values in a Kotlin application or test | [Kotlin Multiplatform](docs/2.0/README.md) · [Install](docs/2.0/install.md) |
| Extract JSON from a file, pipe or website | [Native CLI](docs/cli/first-job.md) |
| Give an agent a local tool with access to specific pages | [MCP over stdio](docs/cli/local-mcp.md) · [Agent Skill](skills/skrape-cli/SKILL.md) |
| Run JavaScript, click and wait for a result | [domBrowser](docs/2.0/browser.md) · [Offline cinema example](docs/2.0/recipes/javascript.md) |

The Kotlin guides target [2.0.0-rc.3](docs/releases/2.0.0.md).
CLI and MCP are source previews for Apple Silicon and Linux x64.
Public CLI downloads are pending. All three run locally without an account.

## Which price belongs to the phone?

The phone costs €499. Its case costs €9.99. Both use the class `.now`.
Scope the price to the product you want.

```sh
printf '%s' '<aside class="now">9.99</aside><main data-offer="phone"><b class="now">499.00</b></main>' |
  skrape extract - --css 'main[data-offer=phone] .now' --one
```

The result contains `{"value":"499.00"}`. If two prices match, the command
reports the conflict. [Follow one offer through Kotlin, CLI and MCP](docs/2.0/clients.md).

In Kotlin, keep the extraction rule separate from the request.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape

val phonePrice = extractor { findSingle("main[data-offer=phone] .now") { text } }

fun fromFile(html: String) = htmlDocument(html).extract(phonePrice)
suspend fun fromWebsite(url: String) = skrape(url, phonePrice)
```

[Run the JVM project](docs/2.0/README.md#run-the-jvm-quickstart) ·
[Share an extractor on Android and iOS](docs/2.0/recipes/mobile.md) ·
[Test an HTML response](docs/2.0/recipes/webtests.md)

## When the page changes after a click

A cinema page already lists times when it opens. After clicking Tomorrow,
wait for the **day** to change. Waiting for any showtime could return today’s list.

```kotlin
val tomorrow = page.snapshot {
    click("#tomorrow")
    waitFor("#shows[data-day=tomorrow]")
}
```

[domBrowser](browser/dom/README.md) runs supported scripts and actions in
an isolated local process without a separate browser download. For precise
layout, graphics or browser APIs outside its coverage, use
[Playwright or direct CDP](docs/2.0/browser.md#when-to-use-chromium).
An agent with an existing browser can [hand over the rendered HTML](cli/handoff/README.md).

## Packages and targets

See the [Gradle and Maven instructions](docs/2.0/install.md) for your target or
[build the CLI](cli/README.md#build-and-try-it). Keep the Kotlin modules on one
version. The CLI has its [own release schedule](docs/cli/roadmap.md).

[Standalone parser](html-parser/README.md) · [Browser backends](docs/2.0/browser.md) ·
[Target matrix](docs/2.0/install.md#packages-and-targets) · [Architecture](docs/2.0/architecture.md)

[Docs](https://docs.skrape.it/) · [Recipes](docs/2.0/recipes.md) · [Migration](docs/2.0/migration.md) · [1.x archive](https://github.com/skrapeit/skrapeit-docs) · [Examples](examples/README.md) · [Kotlin skill](skills/skrapeit/SKILL.md) · [Roadmap](docs/roadmap/README.md) · [Contribute](CONTRIBUTE.md) · [MIT](LICENSE) · [Discussions](https://github.com/skrapeit/skrape.it/discussions) · [Slack](https://kotlinlang.slack.com/archives/CSPDWD4R4) · [Sponsor](https://www.paypal.me/skrapeit)
