# Choose a browser engine

Use [HTTP](fetch.md) if the initial HTML already contains the data.
For JavaScript and DOM interactions, try
[skrape{it} Browser](../../browser/dom/README.md). Its Kotlin entry point
is `domBrowser()`. The bundled worker runs JavaScript and updates the DOM
in an isolated local process. It needs no separate Chromium installation.

**Start small.** [Run one click offline](recipes/javascript.md), then
[wait for the state you need](#wait-for-the-result-of-an-action).
If the page depends on native browser features, [use Chromium](#when-to-use-chromium).
For measured trade-offs, [compare the engines](performance.md).

## Choose how to drive the page

- **Kotlin** — [click and wait](#wait-for-the-result-of-an-action), then
  run your extractor against the snapshot.
- **CLI** — run a [reviewed action plan](../../cli/dom/README.md#run-a-plan-on-one-offline-document).
  Save the final HTML to test the rule again without repeating the action.
- **Agent** — [keep the page open](../cli/sessions.md) while choosing
  among approved steps. Inspect the result after each change. If an
  existing browser has already loaded the page, [reuse its capture](../../cli/handoff/README.md).

The web platform coverage is [documented by feature](../../browser/dom/reference.md#what-runs).
Check the state you need on a representative page before choosing an engine.

[Browser and extraction support matrix](browser-support.md) · [Try a JavaScript page offline](recipes/javascript.md) · [How browsers fit in](architecture.md) · [Share actions across mobile apps](recipes/mobile.md)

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

## Keep a screenshot or PDF alongside the HTML

For an invoice, use [direct CDP capture](../../browser/cdp/README.md#capture-an-invoice-after-one-purchase)
in the JVM development build after rc.3. Pick one viewport PNG or document PDF
before the purchase. `browser.capture(plan, CaptureFormat.PDF)` returns
`snapshot` and caller-owned `bytes` from the same render. No extra navigation
or storage is required. Chromium and the separately tested Linux ARM64 Blood
preview support these outputs. Check `supportedCaptureFormats` on your backend.
An unsupported output stops the plan before the first click. A later failure
returns no partial result. Verify the purchase before attempting it again.

## Where the page runs

[Install a browser module](install.md) for your target. Each backend brings in the shared
`skrapeit-browser` API. A project that only uses browser extraction can depend on that adapter alone.

| Backend | Artifact | Runtime |
| --- | --- | --- |
| [skrape{it} Browser](../../browser/dom/README.md) | `it.skrape:skrapeit-browser-dom` | Bundled JVM renderer on [glibc Linux x64/ARM64 or macOS 14+ ARM64](../../browser/dom/README.md#supported-hosts). One isolated process per document. |
| [WebView](../../browser/webview/README.md) | `it.skrape:skrapeit-browser-webview` | On-device Android WebView or WKWebView. |
| [Remote](../../browser/remote/README.md) | `it.skrape:skrapeit-browser-remote` | JVM, Android, iOS or JS client. Run a server with your choice of engine. |
| Playwright | `it.skrape:skrapeit-browser-playwright` | Automatically prepares Headless Chromium on first use. [Setup and container example](../../browser/playwright/README.md) |
| Direct CDP | `it.skrape:skrapeit-browser-cdp` | Supplied Chromium with direct keyboard and mouse input. [Setup and selector support](../../browser/cdp/README.md) |
| Blood Browser preview | `it.skrape:skrapeit-browser-cdp` | In the development build after rc.3, [supply a verified executable](../../browser/cdp/README.md#try-a-supplied-blood-browser-executable) with `CdpBackend.blood(path)`. Tested on Linux ARM64 with 0.1.12. |
| Managed Blood Browser preview | `it.skrape:skrapeit-browser-blood` | In snapshots after rc.3, [`BloodBrowserBackend()`](../../browser/blood/README.md) installs 0.1.12 on first use on Linux ARM64. Call `prepare()` to populate the verified cache for offline jobs. |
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

### Measure a render before skipping resources

In the development build after 2.0.0-rc.3, the bundled JVM renderer can
[measure one navigation](../../browser/dom/reference.md#measure-one-render).
Read the extracted value and timings from the same call. Running a second
render repeats the actions and may repeat writes.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.ResourcePolicy
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.dom.renderWithProfile
import it.skrape.browser.htmlDocument

suspend fun inspectPrice() {
    val browser = domBrowser(ResourcePolicy.BROWSER, allowUrl = { it.startsWith("https://shop.example/") })
    val request = BrowserRequest("https://shop.example/offer")
    val report = browser.renderWithProfile(request)
    val price = report.snapshot.htmlDocument { findSingle("#price").text }
    check(price == "499" && report.scriptErrors == 0)
    println("${report.requests} requests in ${report.elapsed}, worker launch ${report.launch}")
}
```

To try a smaller load on a repeatable fixture, create
`browser.withSkippedResources(setOf("https://shop.example/badge.js"))`.
Check the extracted fields again. The [offer example](../../examples/browser-poc/dom-profile.md)
also tests an essential stylesheet and script. Keep the original backend
or pass `emptySet()` to restore normal loading. Use `render(request)` to stop profiling.

### Wait for a new price in an existing element

In the development build after rc.3, use a plan when a CSS match alone would still
accept the previous price. This request selects the large size once. It waits for the
new price and SKU before asking for the HTML.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.dom.withConditions
import it.skrape.browser.plan
import it.skrape.browser.render
import kotlin.time.Duration.Companion.seconds

suspend fun largeVariant(url: String): String {
    val plan = BrowserRequest(url, timeout = 10.seconds).plan {
        click("#large")
        waitForText("#price", "499.00")
        waitForAttribute("#price", "data-sku", "large")
        waitForCount(".pending", 0)
    }
    return domBrowser().withConditions().render(plan).html
}
```

| Condition | When the wait ends |
| --- | --- |
| `waitForText` | The first match has the expected `textContent`, including whitespace and hidden text. |
| `waitForAttribute` | The first match has that attribute with the expected value. An empty attribute matches `""`. |
| `waitForCount` | The total number of matches equals the nonnegative count. Zero matches an absent element. |
| `waitForVisible` | Chromium finds a first match with CSS visibility `visible` and a bounding box of positive width and height. Offscreen and transparent elements can pass. |
| `waitForHidden` | Chromium finds no match or the first match fails that visibility check. |

Text and attribute comparisons are literal and case-sensitive. Use `partial = true`
for a nonempty substring. Exact empty text requires an existing empty element.
Missing elements and missing attributes keep those waits pending. Queries search
the document first, then open shadow roots in breadth-first order. The returned
HTML still contains only the light DOM. Each wait observes one instant. Later
operations or page scripts can change the value again.

A plan can contain 64 operations including the request's original actions.
Selectors and values are limited to 1,024 UTF-16 code units each, attribute
names to 128. An unsupported operation rejects the plan before navigation.
The engine checks CSS syntax when it executes the wait. Invalid selectors
fail then, so an earlier click may already have run. All steps share the
request timeout. Cancellation or a timeout cannot undo a submitted action.
Keep using `waitFor(selector)` for the existing CSS presence check.

* On the JVM, `domBrowser().withConditions()` uses the bundled worker. It
  advances virtual timers in 250 ms turns. Extra observations share the virtual
  wait budget and consume the remaining action slots per document. Each probe
  returns the HTML and a preview. Large pages can exhaust the 7 MiB worker
  output budget before reaching 64 steps. A generated script over 16 KiB
  rejects the operation before navigation. A navigation
  resumes the pending wait on the destination. Layout checks are unavailable.
* `CdpBackend(pathToShell)` observes the live Chromium page in real time.
  The [Blood preview](../../browser/cdp/README.md#try-a-supplied-blood-browser-executable)
  supports text, attribute and count checks. Only Chromium offers visibility.
* [Remote v3](../../browser/remote/README.md) checks the selected renderer's
  capabilities before submitting the plan. Use a dedicated authenticated
  endpoint. Existing Remote endpoints continue to handle ordinary requests.

The [repeatable price and counter examples](../../examples/browser-poc/README.md#repeat-the-live-page-checks)
include action counts for the [CLI interaction cases](https://github.com/skrapeit/skrape.it/issues/427).
These calls belong to the Kotlin API.

### Select a size and open a delivery menu

In development builds after rc.3, the [direct Chromium CDP adapter](../../browser/cdp/README.md)
can operate a form, scroll a lazy list into view and move a real browser pointer.
Use one plan and wait for the page's response to each action.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.plan
import it.skrape.browser.render
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

suspend fun deliveryOptions(shell: Path, url: String): String {
    val plan = BrowserRequest(url, timeout = 10.seconds).plan {
        select("#size", value = "XL")
        check("#delivery")
        uncheck("#pickup")
        scrollTo("#more")
        waitForCount(".item", 3)
        hover("#menu")
        waitForVisible("#details")
    }
    return CdpBackend(shell).render(plan).html
}
```

| Control | Behavior on Chromium |
| --- | --- |
| `select` | Choose one enabled option by its exact, case-sensitive DOM value. Empty values work. A multiple select, missing value, duplicate value or disabled option fails. A change sets the selection and dispatches synthetic bubbling `input` then `change` events. |
| `check`, `uncheck` | Set an enabled checkbox's `checked` state through one DOM `click()`. The normal sequence is `click`, `input`, `change`. Radios and other input types fail. Cancelling the click and restoring the old state fails the action. |
| `scrollTo` | Call `scrollIntoView` with instant scrolling and center alignment where possible. The target needs a layout box. A scroll can trigger an intersection observer. The adapter sends no wheel input. |
| `hover` | Wait for a stable, reachable center as for `click`, then send one CDP mouse move without pressing a button. This can activate CSS `:hover` and trusted pointer handlers. |

An enabled control already in the requested state emits no events. Form actions
use the DOM and can work on hidden controls. They do not operate the native
option popup or issue trusted mouse clicks. The checkbox comparison uses
`checked` alone, regardless of `indeterminate`. If a synchronous event handler
replaces the control or the selected option, the plan fails without retrying.
Use a wait to observe a page update. Serializing HTML may omit live property changes.

Controls follow the same [selector search](../../browser/cdp/README.md#css-actions-and-shadow-roots)
and deadline as `click`. The first match wins. A missing target waits, but a
wrong element, disabled fieldset or missing option on a present select fails
at that step with `BrowserFailure`. Wait for dynamically populated options
before calling `select`. An earlier action can already have taken effect.

Only direct Chromium CDP currently declares these controls. A plan with a
control rejects Blood, domBrowser, Remote v3 and other unsupported backends
before navigation or an earlier click. The [staged consumer](../../examples/published-kmp/src/jvmTest/kotlin/it/skrape/consumer/PublishedBrowserControlsTest.kt)
uses `plan.validateFor(backend)` to check support without starting a browser.

### Wait for navigation or a response after one click

In the development build after rc.3, a plan can wait for an event that might
arrive before the click returns. Each wait clicks the first matching element
once. Omit a separate `click` on that control.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.plan
import it.skrape.browser.render
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

suspend fun tomorrowShows(shell: Path): String {
    val cinema = "https://cinema.example"
    val plan = BrowserRequest("$cinema/", timeout = 10.seconds).plan {
        waitForNavigation(click = "#schedule", url = "$cinema/shows")
        waitForResponse(click = "#tomorrow", url = "$cinema/api/shows?day=tomorrow")
        waitForAttribute("#shows", "data-day", "tomorrow")
    }
    return CdpBackend(shell).render(plan).html
}
```

The first click opens a new document. The next step clicks Tomorrow and
waits for a `200` response to the specified `GET` request. The page may still
be updating the list, so the last step checks the rendered day.
See the [matching rules](../../browser/cdp/README.md#observe-a-click)
for redirects, fragment and history changes, other methods and status codes.

| Backend | `waitForNavigation` | `waitForResponse` |
| --- | --- | --- |
| Direct Chromium CDP | Main frame | Main-frame Fetch and XHR |
| Blood, domBrowser, Playwright, Remote and other bundled adapters | Unsupported | Unsupported |

Check support with `plan.validateFor(backend)` before rendering. If you only
need the displayed day, choose the [portable click and CSS wait](#wait-for-the-result-of-an-action)
up front. It checks the rendered result without confirming a network event.
Avoid running a second plan after a timeout. The click may have succeeded.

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

## Read a JavaScript value with its page

The development build after rc.3 lets a trusted Kotlin application read
hydration data from the same Chromium page as its actions. The existing
`javascript` action still discards its return value. Use `evaluate` for one
final expression and its matching snapshot.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.evaluate
import it.skrape.browser.plan
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json

suspend fun largeVariant(shell: Path, url: String): Pair<String, String> {
    val plan = BrowserRequest(url, timeout = 10.seconds).plan { click("#large") }
    val result = CdpBackend(shell).evaluate(
        plan,
        waitUntil = "window.variant?.sku === 'large'",
        expression = "({sku: window.variant.sku, price: String(window.variant.price)})",
    )
    val variant = Json.decodeFromString<Map<String, String>>(result.json)
    return result.snapshot.url to variant.getValue("price")
}
```

Add `kotlinx-serialization-json` for the optional [typed decoding example](../../examples/published-kmp/src/commonTest/kotlin/it/skrape/consumer/PublishedEvaluationTest.kt).
`result.json` holds the JSON text. Reading or decoding it again runs no code
on the page. A predicate must be safe to repeat and must return a boolean.
The adapter awaits promises from both expressions. Once ready, it reads the
value once and collects the URL and light DOM in the same JavaScript turn.
An expression can read an open shadow root directly.

If a click starts navigation, wait for a marker on the destination page
with `waitForText` or another condition in the plan. A future navigation
may start after the read. A document change detected during evaluation
fails with `NAVIGATION`. Loading, actions, predicate and read share one
deadline. A timeout raises `BrowserTimeout`. Cancellation propagates.
Neither case triggers a retry or reverses a completed action.

Each source is limited to 16 KiB of UTF-8. The predicate and read each count
toward the 64 operations. `stepIndex` counts from zero. JSON `null` succeeds.
`BrowserEvaluationException.reason` distinguishes the other outcomes.

| Reason | Example |
| --- | --- |
| `UNDEFINED` | The final expression returned `undefined`. |
| `SCRIPT`, `INVALID_PREDICATE` | An expression threw, a promise rejected or a predicate returned a non-boolean value. |
| `NOT_JSON`, `CYCLE` | A BigInt, non-finite number, nested undefined, accessor, sparse array or cyclic reference cannot be returned. Use primitives, plain data objects and dense arrays. |
| `DEPTH_LIMIT`, `BYTE_LIMIT` | The value exceeds 16 nested objects or arrays, counting the outer container, or 64 KiB of serialized UTF-8. |

Use only application-owned expressions on trusted pages. Never interpolate
page data into code. Treat the result and snapshot as sensitive. Direct
Chromium CDP supports this API. Blood, domBrowser and other backends without
the required capabilities fail before the first action. [Remote v3](../../browser/remote/README.md#read-a-server-configured-value)
can expose a server-configured read to an authenticated client. Declarative
CLI and MCP jobs accept no expressions.

## Collect an attachment after one click

In the development build after rc.3, the [local Chromium file API](../../browser/cdp/README.md#upload-files-and-collect-one-receipt)
can supply approved bytes to a trusted multipart form and collect one
same-origin receipt. For an attachment link, omit the upload. Choose the
result name and byte limit in the application. Only local direct Chromium
supports this operation. Existing action plans, hosted services and agent
interfaces have no access to local files.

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
