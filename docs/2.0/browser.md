# Choose a browser engine

Start with [HTTP](fetch.md) if the first response contains your data. When a
script or a click reveals it, try [skrape{it} Browser](../../browser/dom/README.md).
The JVM package contains its own headless browser. It runs locally without a
Chromium installation, driver, browser download at startup or remote service.

[Try a JavaScript page offline](recipes/javascript.md) · [How browsers fit in](architecture.md) · [Share actions across mobile apps](recipes/mobile.md)

For a Kotlin/Native application on macOS or Linux, the separate
[desktop preview](../decisions/0007-native-dom-worker.md) runs offline sessions
with a verified companion worker. Its [online factory](../decisions/0008-native-online.md)
also accepts an HTTP transport and a required URL policy. Both paths use
a local build outside the 2.0 release.

For trusted offline fixtures, the [experimental portable renderer](../../browser/dom/portable/README.md)
builds from source for all 17 QuickJS targets, including WasmWASI. It executes
inline scripts and actions in process. Keep untrusted sites in the isolated worker.

## When to use Chromium

For a cinema schedule, a click and a wait may be all you need. A seat map that
depends on precise layout, WebGL or browser APIs [outside our coverage](../../browser/dom/reference.md#what-runs)
may need Chromium. Choose how you want to run it.

- **[Playwright](../../browser/playwright/README.md)** manages Headless Chromium for you. The adapter prepares it on first use unless you provision it ahead of time.
- **[Direct CDP](../../browser/cdp/README.md)** launches the Chromium Headless Shell you supply. CDP is the Chrome DevTools Protocol that skrape{it} uses to control it.

You choose the backend explicitly. Keep the same extraction rules and check the
result on a representative page. A different browser can change what the site returns.

## Where the page runs

[Install a browser module](install.md) for your target. Each backend brings in the shared
`skrapeit-browser` API. A project that only uses browser extraction can depend on that adapter alone.

| Backend | Artifact | Runtime |
| --- | --- | --- |
| [skrape{it} Browser](../../browser/dom/README.md) | `it.skrape:skrapeit-browser-dom` | Bundled JVM renderer on [glibc Linux x64/ARM64 or macOS 14+ ARM64](../../browser/dom/README.md#supported-hosts). One isolated process per document. |
| [WebView](../../browser/webview/README.md) | `it.skrape:skrapeit-browser-webview` | On-device Android WebView or WKWebView. |
| [Remote](../../browser/remote/README.md) | `it.skrape:skrapeit-browser-remote` | JVM, Android, iOS or JS client. Run a server with your choice of engine or use [Cloud](https://docs.skrape.it/cloud). |
| Playwright | `it.skrape:skrapeit-browser-playwright` | Automatically prepares Headless Chromium on first use. [Setup and container example](../../browser/playwright/README.md) |
| Direct CDP | `it.skrape:skrapeit-browser-cdp` | Supplied Chromium with direct keyboard and mouse input. [Setup and selector support](../../browser/cdp/README.md) |
| Blood Browser preview | `it.skrape:skrapeit-browser-cdp` | In the development build after rc.3, [supply a verified executable](../../browser/cdp/README.md#try-a-supplied-blood-browser-executable) with `CdpBackend.blood(path)`. Tested on Linux ARM64 with 0.1.12. |
| Lightpanda | `it.skrape:skrapeit-browser-lightpanda` | Automatically prepares Lightpanda for JavaScript and common DOM workflows. [Setup and capabilities](../../browser/lightpanda/README.md) |
| Moli Fetch | `it.skrape:skrapeit-browser-moli` | Automatically prepares Moli on Linux, macOS and Windows for HTML rendering and a selector wait. [Setup](../../browser/moli/README.md) |
| [HtmlUnit](../../browser/htmlunit/README.md) | `it.skrape:skrapeit-browser-htmlunit` | In-process JavaScript rendering and form interaction on Java 17 or newer. |

## Wait for the result of an action

A cinema shows today’s screenings on load. The button replaces them in place.
Wait for the day to change. Waiting for any `time` would also match the old list.

```kotlin
import it.skrape.browser.BrowserBackend
import it.skrape.browser.extract
import it.skrape.browser.skrape
import it.skrape.core.extractor
import it.skrape.selects.html5.time

val shows = extractor { "#shows li:not(.sold-out)" { time { eachText } } }

suspend fun tomorrow(browser: BrowserBackend, listing: String) = skrape(browser) {
    request {
        url = listing
        actions {
            click("#tomorrow")
            waitFor("#shows[data-day=tomorrow]")
        }
    }
    extract(shows)
}
```

Pass `domBrowser()` as the first argument to `tomorrow` for [skrape{it} Browser](../../browser/dom/README.md).
Switch to `PlaywrightBackend()` or `CdpBackend(pathToShell)` with the corresponding dependency.
All three support the same click and wait. For a service you control, the [container example](../../examples/playwright-jvm/README.md)
serves Remote requests with Chromium. A [custom renderer](custom.md) can implement the same contract.

In the development build after 2.0.0-rc.3, [direct CDP actions](../../browser/cdp/README.md#css-actions-and-shadow-roots)
can also target controls inside open shadow roots. The returned HTML still contains the light DOM.

For a script-heavy feed on the JVM, import `it.skrape.browser.dom.DomResourceProfile`
and try `domBrowser(profile = DomResourceProfile.EXTENDED, parallelism = 2)`.
The [execution profile](../../browser/dom/reference.md#execution-profiles) changes the
QuickJS time and heap limits. Network permissions and the request timeout stay the same.

## Choose a browser before rendering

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
| skrape{it} Browser, HtmlUnit, Playwright, direct CDP | Wait, fill, click, press and JavaScript | Conditional on a matching document response |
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
[server](../../browser/remote/README.md). The [plan compatibility decision](../decisions/0009-browser-plans.md)
explains how future operations can coexist with these five actions.

Use `val page = backend.render(request)` to read `page.html`, `page.url` and
`page.navigation?.status`. A history change can leave the final URL without a matching
response. `backend.asFetcher()` requires an HTTP status. It throws `NavigationUnavailable`
before starting a known HTML-only mode. Conditional and unknown modes can execute actions
before that exception if the response is absent or belongs to a different URL. After a URL
change, the adapter requires a matching `responseUrl`. A fragment change alone keeps the same document. Avoid retrying actions automatically.

## Inspect requests from a DOM render

Use [`renderWithTrace`](../../browser/dom/reference.md#inspect-a-render) for private
diagnostics with the final snapshot. For a public regression fixture, use
[`DomBackend.record`](../../browser/dom/reference.md#record-a-public-fixture) and
approve only known responses. Each call performs a render. Check `complete` and
the individual omissions before relying on the recorded sequence.

To run the scripts again after stopping the server, call
[`backend.replay(request, recording)`](../../browser/dom/reference.md#replay-a-trusted-fixture).
Use a trusted fixture and a renderer with network access disabled. The host checks
every approved GET in order, including repeated URLs. Use the CLI saved-run
workflow when you only need to compare extraction rules on inert HTML.

The [staged offer example](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedOfferWorkflowTest.kt)
reads a saved price and clicks a variant once. The click updates the URL through
the History API without loading that URL. The example then records a separate
passive request for the public variant page and its script. Replay checks the
SKU and price offline. If the selection has no independent public URL, keep
the rendered HTML and parse that snapshot instead of repeating the click.

## Extract from a rendered page

Import `it.skrape.browser.extract` and pass the same mapping used
for local HTML or HTTP. The first `response` or `extract` runs the actions. Both read the
same snapshot, even if the backend has no HTTP metadata. Call `render()` explicitly to
run the actions again. This can submit a form twice. A failed or cancelled render also
requires explicit retry. Start a new `skrape` block to change the request.
