# How skrape{it} works

Every extraction has two parts. **Get the document**, then **read the fields**.
You can change how a page loads while keeping the rule that reads it. That
lets you test a rule on a saved document and reuse it after a browser click.

[Compare the interfaces](#what-the-clients-share) · [Compare other tools](#if-you-already-use-other-tools) · [See the timings](performance.md)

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

| If you use… | Keep it for… | What skrape{it} adds |
| --- | --- | --- |
| [jsoup](https://jsoup.org/) | Parsing, editing and querying markup on the JVM | Kotlin blocks that map a row directly to a type, reusable across local HTML, HTTP and browser snapshots |
| [Ksoup](https://github.com/fleeksoft/ksoup) | HTML and XML processing in Kotlin Multiplatform | A common workflow for typed extraction, assertions and optional browser actions, plus a native CLI for scripts |
| [Playwright](https://playwright.dev/java/docs/browsers) | Cross-browser testing, layout and full browser automation | Use the [Chromium adapter](../../browser/playwright/README.md) with the same extraction rules, or use domBrowser for supported interactions without a separate Chromium installation |
| Lightpanda, Moli or a browser an agent already controls | Producing a rendered document | [Hand over a capture](../../cli/handoff/README.md), check expected matches and replay a saved extraction without repeating the interaction |
| Spring MockMvc or Ktor | Exercising your application’s routes | [Assert what the page contains](recipes/webtests.md) alongside the HTTP status |

The library uses its own [parser](../../html-parser/README.md). Check selectors
against representative markup when switching parsers, especially for malformed HTML.

## Useful combinations

- **Kotlin + a test fixture.** Define the return type once and test missing or duplicate fields without a network request.
- **CLI + an existing browser.** Capture a page after a user action, then inspect the HTML repeatedly without navigating again.
- **CLI + local MCP.** Validate a job in a terminal. Give an assistant access to that same job and ask it to explain the fields behind a result.

## Bring your own pieces

Reuse a configured Ktor client, implement `Fetcher<T>` for another transport
or supply a `BrowserBackend`. [Extend the DSL](custom.md) in your own module.

## Where Cloud fits

All local examples run without an account. If rendering has to run on
another machine, the [remote backend](../../browser/remote/README.md)
sends a plan to a server and returns HTML for local extraction. A scheduled
feed instead returns previously extracted rows. Check their timestamp
before using them for a time-sensitive comparison.

## Module boundaries

The Kotlin modules supply the parser, HTTP transport and optional browser
adapters. The [CLI engine](../../cli/engine) evaluates recipes using the
public parser API. The [application](../../cli/app) owns commands,
permissions, sessions and MCP. The library has no CLI dependency.

The combined CLI links [privately staged Native modules](../../cli/dom/README.md#build-against-a-pinned-library).
Keep the executable used to save a run if you need to repeat it after an upgrade.
