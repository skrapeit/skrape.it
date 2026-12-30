# How skrape{it} works

You need tomorrow’s cinema schedule. Getting the right page and extracting
the available times are separate steps. You can change one without rewriting
the other.

## Choose the lightest way to get the page

| Where the data lives | Start with |
| --- | --- |
| A saved document or test response | [Parse the HTML](parse.md) |
| The initial response | [Fetch it over HTTP](fetch.md) |
| A script or interaction | [Run a DOM action](browser.md#wait-for-the-result-of-an-action) |
| A tab that already has the right state | [Hand over a capture](../../cli/handoff/README.md) |
| A page that depends on layout or graphics | [Use Chromium](browser.md#when-to-use-chromium) |
| A mobile app’s own browser | [Use a WebView](../../browser/webview/README.md) |

## From a page to Kotlin

The [parser](../../html-parser/README.md) builds a document. A CSS selector
picks the relevant nodes. An extractor maps each match to a value.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape
import it.skrape.selects.html5.time

val available = extractor { "#shows li:not(.sold-out)" { time { eachText } } }

fun fromFile(html: String) = htmlDocument(html).extract(available)
suspend fun fromWebsite(url: String) = skrape(url, available)
```

Test the mapping on a saved listing. If the page needs a click, apply
the same `available` extractor to the [updated HTML](recipes/javascript.md).

## What the clients share

All clients use the same HTML parser and CSS selectors. Their inputs and
outputs reflect who controls the process.

| Client | Who supplies the rule | Result |
| --- | --- | --- |
| [Kotlin](README.md) | Your code calls an extractor | Typed values and assertions |
| [CLI](../cli/first-job.md) | A shell passes a selector, recipe or job | Rows, diagnostics, evidence and exit status |
| [MCP](../cli/local-mcp.md) | The host binds a document or job and exposes tools | Structured tool results over stdio |

MCP starts the CLI. Both use the same evaluator for recipes, jobs and
evidence. The browser produces a snapshot before extraction. Saving that
snapshot lets you check a different selector without repeating a click.
[Compare the three interfaces on one offer](clients.md).

## Module boundaries

| Part | Owns | Depends on |
| --- | --- | --- |
| `html-parser` | HTML, XML and CSS queries | `dsl` |
| `fetcher-base` and `fetcher-async` | Request contracts and HTTP transport | DSL and the selected platform client |
| `browser` and its providers | Actions, observation and snapshots | Fetcher contracts and parser |
| `cli/engine` | Recipes, projections and diagnostics | Public parser API and JSON |
| `cli/app` | Commands, files, permissions, sessions and MCP | Engine and the providers selected at link time |

The CLI has a separate Gradle build. The local variant resolves the parser
from the checkout. The combined variant links [privately staged Native modules](../../cli/dom/README.md#build-against-a-pinned-library).
No library module depends on the CLI. Keep the executable used to save a
run if you need to repeat it after an upgrade.

## What comes with skrape{it} Browser?

The [JVM artifact](../../browser/dom/README.md#supported-hosts) bundles
the domBrowser worker. The [combined CLI](../../cli/dom/README.md) embeds
a worker for the target platform. Both run supported page scripts in an
isolated process. An action can change the DOM, so wait for a condition
that proves the expected change before reading the result.

## What Kotlin Multiplatform buys you

Keep the data model, extractor and fixture tests in shared code.
A server can fetch the HTML while a mobile app gets its page from a
WebView. When the cinema changes its markup, fix the shared mapping and
run the same tests. [See the Android and iOS example](recipes/mobile.md).

## If you already use other tools

| Tool | Where skrape{it} fits |
| --- | --- |
| [jsoup](https://jsoup.org/) or [Ksoup](https://github.com/fleeksoft/ksoup) | Start with familiar CSS selection. Add a reusable Kotlin extractor, an assertion or an isolated script step when the task needs it. |
| [Playwright](https://playwright.dev/java/docs/browsers) | Keep your browser for full browser automation. The skrape{it} Playwright adapter runs Chromium behind the same Kotlin action and extraction APIs. |
| Lightpanda, Moli or Obscura | Keep the rendered capture and apply a [repeatable rule](../../cli/handoff/README.md) to it. |
| Spring MockMvc or Ktor | [Assert on HTML](recipes/webtests.md) alongside the HTTP status. |

## Bring your own pieces

Reuse a configured Ktor client, implement `Fetcher<T>` for another transport
or supply a `BrowserBackend`. [Extend the DSL](custom.md) in your own module.

## Where Cloud fits

All local examples run without an account. If rendering has to run on
another machine, the [remote backend](../../browser/remote/README.md)
sends a plan to a server and returns HTML for local extraction. A scheduled
feed instead returns previously extracted rows. Check their timestamp
before using them for a time-sensitive comparison.
