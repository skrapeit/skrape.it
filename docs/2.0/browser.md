# Choose a browser engine

Start with HTTP when the response already contains the data. For content added by
JavaScript, try [domBrowser](../../browser/dom/README.md) on a supported JVM host.
Use HtmlUnit for simple interactions when you need a pure JVM runtime. Choose
Playwright or CDP with Chromium when the result depends on layout, graphics or
browser APIs the lighter engines lack. Check the actual values your selectors
return on representative pages before changing engines.

## Where the page runs

[Install a browser module](install.md) for your target. Each backend brings in the shared
`skrapeit-browser` API. A project that only uses browser extraction can depend on that adapter alone.

| Backend | Artifact | Runtime |
| --- | --- | --- |
| [domBrowser](../../browser/dom/README.md) | `it.skrape:skrapeit-browser-dom` | Bundled QuickJS-NG on glibc Linux x64/ARM64 or macOS 14+ ARM64. Runs scripts in a fresh process per document. |
| [WebView](../../browser/webview/README.md) | `it.skrape:skrapeit-browser-webview` | On-device Android WebView or WKWebView. |
| [Remote](../../browser/remote/README.md) | `it.skrape:skrapeit-browser-remote` | JVM, Android, iOS or JS client. Run a server with your choice of engine or use [Cloud](https://docs.skrape.it/cloud). |
| Playwright | `it.skrape:skrapeit-browser-playwright` | Automatically prepares Headless Chromium on first use. [Setup and container example](../../browser/playwright/README.md) |
| Direct CDP | `it.skrape:skrapeit-browser-cdp` | Supplied Chromium with direct keyboard and mouse input. [Setup and selector support](../../browser/cdp/README.md) |
| Lightpanda | `it.skrape:skrapeit-browser-lightpanda` | Automatically prepares Lightpanda for JavaScript and common DOM workflows. [Setup and capabilities](../../browser/lightpanda/README.md) |
| Moli | `it.skrape:skrapeit-browser-moli` | Run JavaScript on Linux, macOS and Windows. Use interactive actions on Linux and macOS. [Setup](../../browser/moli/README.md) |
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

[Run this example with domBrowser](../../browser/dom/README.md) or supply another backend with click
and wait support. For a service you control, the [container example](../../examples/playwright-jvm/README.md)
serves Remote requests with Chromium. A [custom renderer](custom.md) can implement the same contract.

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
| `MoliFetchBackend` | No action or one CSS wait | Guaranteed |
| `MoliBackend` in fetch mode | Optional CSS wait followed by an optional script | Guaranteed |
| `MoliBackend` over CDP on Linux and macOS | All other sequences, including form actions | Conditional on a matching document response |
| Lightpanda with no action or one CSS wait | Render or wait | Guaranteed |
| Lightpanda with other actions | All five actions | Unsupported |
| DOM, HtmlUnit, Playwright, direct CDP | Wait, fill, click, press and JavaScript | Conditional on a matching document response |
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
[server](../../browser/remote/README.md).

Use `val page = backend.render(request)` to read `page.html`, `page.url` and
`page.navigation?.status`. A history change can leave the final URL without a matching
response. `backend.asFetcher()` requires an HTTP status. It throws `NavigationUnavailable`
before starting a known HTML-only mode. Conditional and unknown modes can execute actions
before that exception if the response is absent or belongs to a different URL. After a URL
change, the adapter requires a matching `responseUrl`. A fragment change alone keeps the same document. Avoid retrying actions automatically.

## Extract from a rendered page

Import `it.skrape.browser.extract` and pass the same mapping used
for local HTML or HTTP. The first `response` or `extract` runs the actions. Both read the
same snapshot, even if the backend has no HTTP metadata. Call `render()` explicitly to
run the actions again. This can submit a form twice. A failed or cancelled render also
requires explicit retry. Start a new `skrape` block to change the request.
