# How skrape{it} works

skrape{it} separates how you obtain a document from how you read it.
The same selector can run on a test fixture, an HTTP response or a browser snapshot.
Choose the execution environment first, then the least expensive way to obtain the data.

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

The [parser](../../html-parser/README.md) builds a document. The [Kotlin DSL](dsl.md)
selects nodes, controls the number of matches and maps their values into your types.
A named extractor can accept a document or a single row. HTTP and browser adapters
supply the document. A saved fixture lets you test the mapping independently.

> 1. [Document](parse.md)
> 2. [Scoped selectors](dsl.md)
> 3. [Kotlin objects](extractors.md)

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

The [portable build](../../browser/dom/portable/README.md) runs inline scripts
and actions on trusted offline fixtures across 17 targets. It runs in process
and has no network access or live sessions. The combined CLI instead uses the
[Native desktop modules](../decisions/0008-native-online.md) and an isolated
worker. These source builds are separate from the [Maven packages](install.md).

## What Kotlin Multiplatform buys you

Keep the data model, extractor and fixture tests in shared code.
A server can fetch the HTML while a mobile app gets its page from a
WebView. When the markup changes, update the shared mapping and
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
