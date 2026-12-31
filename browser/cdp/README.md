# Direct CDP backend

Launch your own Chromium Headless Shell and drive it through the Chrome DevTools Protocol
on Linux or macOS (JVM 17+). Choose this when you manage the executable and need real
keyboard and mouse input. [Playwright](../playwright/README.md) can provision Chromium
for you. [skrape{it} Browser](../dom/README.md) ships with its own renderer.

[Configure Maven Central](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-cdp:2.0.0-rc.3")
}
```

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.Key
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.extract
import it.skrape.browser.skrapeBlocking
import java.nio.file.Path

val browser = CdpBackend(Path.of("/opt/chromium/chrome-headless-shell"))
val heading = skrapeBlocking(browser) {
    request {
        url = "https://www.wikipedia.org/"
        timeout = 15.seconds
        actions {
            waitFor("#searchInput")
            fill("#searchInput", "Kotlin (programming language)")
            press(Key.Enter)
            waitFor("#firstHeading")
        }
    }
    extract { "#firstHeading" { text } }
}
```

Provide a Chromium Headless Shell for the target OS and architecture. The test suite
uses the Chromium version pinned by the [Playwright module](../playwright/README.md#provision-chromium).
Its installer can prepare Chromium during the build. Copy the complete Headless Shell
directory into the deployment and include Chromium's native libraries in your Linux image.
The application depends only on the CDP adapter. Chromium uses its sandbox and talks to the
adapter over a private process pipe.
[Chromium DevTools pipe](https://chromium.googlesource.com/chromium/src/+/main/content/browser/devtools/devtools_pipe_handler.cc)

## Try a supplied Blood Browser executable

The development build after 2.0.0-rc.3 adds `CdpBackend.blood` in the same JVM
artifact. Choose it for an individual job. The existing `CdpBackend(path)`
constructor continues to select Chromium. Both use a
[private DevTools pipe](https://github.com/context-dot-dev/blood-browser/blob/v0.1.12/docs/CDP.md).
The adapter opens no control port and uses no Playwright driver. It starts the
file you supply. Verify its origin, version and digest before use. The adapter
checks that the file is executable and makes no attempt to identify, install
or substitute a browser.

For automatic installation on Linux ARM64, opt into the separate
[managed Blood Browser preview](../blood/README.md) in a snapshot build.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.htmlDocument
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

suspend fun readOffer(executable: Path, localFixture: String): String {
    val browser = CdpBackend.blood(executable)
    val request = BrowserRequest(localFixture, timeout = 15.seconds).apply {
        actions {
            click("#blue")
            waitFor("#price[data-variant=blue]")
        }
    }
    return browser.render(request).htmlDocument { findSingle("#price").text }
}
```

**Qualification on Linux ARM64** used [Blood Browser 0.1.12](https://github.com/context-dot-dev/blood-browser/releases/tag/v0.1.12),
Temurin 21, glibc, `/bin/sh`, a writable temporary directory and loopback-only
networking. The JVM module targets Java 17. Linux x64 and macOS ARM64 remain
unverified for Blood. Recheck each binary and host before relying on them.

- The 15 integration cases cover final URL, status, repeated cookies, history
  changes, waits, form input, click, Enter, JavaScript, timeouts, cancellation,
  proxy routing and origin-scoped headers. HTTP proxies with and without
  authentication are supported. Blood mode rejects SOCKS5, custom CONNECT
  headers and remote proxy profiles.
- The [offline qualification](../../examples/browser-poc/benchmark.md#qualify-blood-browser)
  passed all seven browser cases and 13 TodoMVC workflows on browser-fixtures
  0.2.0. The selector timeout counts only after the fixture is ready. The
  [30-round comparison](https://github.com/skrapeit/skrape.it/pull/479) includes
  a prior jQuery miss and the rerun after waiting for the fixture's ready signal.
- All eight proxy contract cases passed over direct CDP. In a separate check
  with the same executable, Playwright Java 1.65.2 failed the authenticated
  proxy plus custom header case with `Fetch.continueRequest: Invalid InterceptionId`.
  That observation applies to this combination only.

To repeat the integration cases after preparing dependencies, run from the
repository root on the isolated Linux ARM64 host with JDK 25 for Gradle.

```sh
export SKRAPE_BLOOD=/absolute/path/to/blood-browser
./gradlew --offline :integrationtests:test -PbloodBrowserTests=true \
  --tests '*BloodBrowserBackendTest*'
```

Use trusted fixtures only. The [upstream isolation guidance](https://github.com/context-dot-dev/blood-browser/blob/v0.1.12/SECURITY.md)
explains why worker processes cannot isolate tenants. For untrusted page testing,
use a disposable environment without secrets or shared user data, deny outbound
network access and limit CPU, memory and process counts. Keep automation endpoints
private. This preview does not qualify a shared browser service.

## Capture an invoice after one purchase

The development build after rc.3 adds `capture` to the JVM CDP adapter. Ask
for one file on the same render that selects the HTML. Choose the output
before submitting the form. Calling `render` and then `capture` would run the
purchase twice.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.BrowserCapture
import it.skrape.browser.cdp.CaptureFormat
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.cdp.capture
import it.skrape.browser.cdp.supportedCaptureFormats
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

suspend fun invoice(browserPath: Path, url: String): BrowserCapture {
    val browser = CdpBackend(browserPath)
    check(CaptureFormat.PDF in browser.supportedCaptureFormats)
    val purchase = BrowserRequest(url, timeout = 15.seconds).plan {
        click("#purchase")
        waitForAttribute("#invoice", "data-state", "paid")
    }
    val receipt = browser.capture(
        plan = purchase,
        format = CaptureFormat.PDF,
        viewportWidth = 1280,
        viewportHeight = 720,
        maxBytes = 2 * 1024 * 1024,
    )
    receipt.snapshot.htmlDocument { check(findSingle("#invoice").text.isNotBlank()) }
    return receipt
}
```

### Choose the scope

| Output | What the browser captures |
| --- | --- |
| `CaptureFormat.PNG` | Visible viewport at the current scroll position, one device pixel per CSS pixel. No stitching, full-page mode or element crop. |
| `CaptureFormat.PDF` | Entire document using print styles, A4 paper, background graphics, browser margins and no added header or footer. Print layout may differ from the screen. |

Both use a desktop viewport set before navigation. The default is 1280 × 720.
Each side can be 1 through 4096 CSS pixels with at most 4,194,304 pixels in total.
Before printing, the adapter rejects a screen layout wider than 16,384 or taller
than 65,536 CSS pixels. Print styles can change pagination.

The default and maximum file limit is 8 MiB. Lower `maxBytes` to any positive
byte count. PDF reads use chunks of at most 64 KiB. PNG arrives as one base64
reply constrained by the viewport. The limit covers the returned file. Allow
additional memory for rendering, the CDP messages and the HTML. Restrict
browser resources separately when running untrusted pages.

### Timing and failure

The adapter checks support and options before opening a page. An unsupported
backend raises `UnsupportedBrowserOption`. Capture follows the last operation
under the plan's deadline. Wait explicitly for the data, fonts or images you
need. The adapter checks the main document loader, URL and serialized HTML
across capture. A pending navigation, detected change, invalid file or exceeded
output limit fails the call with `BrowserFailure`. A deadline raises
`BrowserTimeout`. Cancellation stops the dedicated process. There is no
partial result or automatic retry. An earlier purchase may have succeeded.

HTML and pixels are observed consecutively. A canvas, animation, frame,
input value or transient DOM change can look different without changing
the final HTML. Choose a stable state before capturing.

### Ownership and verification

The caller owns `receipt.bytes`. The library returns them in memory. It does
not save an artifact, upload it or add bytes to ordinary HTML snapshots.
The browser can use its temporary profile and scratch storage while rendering.
Treat the snapshot, links, metadata and visible form fields as sensitive.
Keep them out of logs. Choose access controls and retention for any saved
or transmitted copies. Delete those copies when no longer needed. Calling
`receipt.bytes.fill(0)` clears that array only. It cannot erase other copies
or immutable strings.

The [local invoice tests](../../integrationtests/src/test/kotlin/NativeBrowserCaptureTest.kt)
check one page visit and one purchase. They compare the HTML marker with a PNG
pixel and with a link beyond the first printed page. The shared cases cover
both byte limits, oversized documents, cancellation and error redaction.
Chromium Headless Shell 160.0.8195.19 on macOS ARM64 also passed cancellation
during printing and detection of a persistent change made by `beforeprint`.
Blood Browser 0.1.12 passed the shared cases separately on Linux ARM64 with
Temurin 21 and loopback-only networking. Recheck other binaries and platforms.

```sh
SKRAPE_CHROMIUM=/path/to/chrome-headless-shell ./gradlew --offline :integrationtests:test \
  -PnativeBrowserTests=true --tests NativeBrowserCaptureTest
SKRAPE_BLOOD=/path/to/blood-browser ./gradlew --offline :integrationtests:test \
  -PbloodBrowserTests=true --tests BloodBrowserCaptureTest
```

## Proxy and request headers

```kotlin
val title = skrapeBlocking(browser) {
    request {
        url = productUrl
        proxy {
            host = gatewayHost
            port = gatewayPort
            username = gatewayUser
            password = gatewayPassword
        }
        headers { "Accept-Language" to "de-DE" }
        actions { waitFor("#products") }
    }
    extract { titleText }
}
```

Each Chromium process uses the selected proxy for the whole render, including redirects,
subresources and interactions. Use `proxy = "http://localhost:8080"` for an anonymous HTTP
proxy or `proxy = "socks5://localhost:1080"` for anonymous SOCKS5. With an explicit proxy,
local destinations also use it. Chromium's [implicit bypass rules](https://chromium.googlesource.com/chromium/src/+/main/net/docs/proxy.md)
would otherwise send them directly.

The adapter answers HTTP proxy challenges over the private DevTools pipe and only for
that endpoint. Credentials stay out of process arguments. Origin headers apply to the
initial scheme, host and effective port. The adapter checks this scope again on every
redirect. Authenticated SOCKS5 and custom CONNECT headers are rejected before launch.

## CSS actions and shadow roots

In the development build after 2.0.0-rc.3, `waitFor`, `fill` and `click` first look for a match
in the top-level document. If there is none, they search open shadow roots one level at a time,
in host order. Each root evaluates the entire CSS selector independently. For a button inside a
component, use `click("#apply")`. A descendant selector such as `"shop-filter #apply"` cannot cross
the shadow boundary. Closed roots and iframe documents stay outside the search.

Fill targets text inputs or textareas. Clicks wait for the element's bounds to match across two
animation frames, verify it is still the first match and check its center in the element's own
root. When the browser exposes Web Animations, clicks also wait for finite transform
animations on the target, including their start delay. Paused animations and unrelated
effects such as opacity do not require a separate wait. A covered center fails the click.
Searches and stability checks share the render deadline. The adapter sends one mouse press and
release and never retries the click. Use `waitFor` to check the resulting state or destination page.

The snapshot still serializes the light DOM. A successful `waitFor("#apply")` inside a component
does not make the button available to HTML extractors. Extract a result the page exposes in the
light DOM, such as a filter summary or a new product price.

After rc.3, [Chromium plans](../../docs/2.0/browser.md#select-a-size-and-open-a-delivery-menu)
also support `select`, `check`, `uncheck`, `scrollTo` and `hover`. Form controls
use simulated DOM actions. Hover uses CDP pointer input at the same stable
center as click. The supplied Blood engine rejects plans with these controls.
See the [local runtime tests](../../integrationtests/src/test/kotlin/NativeBrowserControlsTest.kt)
for event order, disabled controls and a menu that requires a trusted pointer.

## Observe a click

In development builds after rc.3, [wait for navigation or a response](../../docs/2.0/browser.md#wait-for-navigation-or-a-response-after-one-click)
with `CdpBackend(pathToShell)`. Both operations use the usual CSS target
checks. The adapter starts listening immediately before the mouse press
and clicks once. Only events from the main frame count. Use absolute HTTP(S)
URLs without credentials. Match Chromium's URL exactly, including the query.

- `waitForNavigation` matches the final URL after redirects, including any
  fragment. The default `BrowserNavigationKind.DOCUMENT` requires a new
  document and its `DOMContentLoaded` event. For changes within the same
  document, pass `kind = BrowserNavigationKind.FRAGMENT` for a fragment
  change or `kind = BrowserNavigationKind.HISTORY` for a History API change.
- `waitForResponse` matches a Fetch or XHR request started during observation.
  Supply the final response URL without a fragment. Match the case-sensitive
  method and exact status. Defaults are `method = "GET"` and `status = 200`.
  Status codes from 200 through 599 are valid. If the click loads a new
  document, the observer drops pending requests from the old document
  and follows the new one, including fetches during parsing. Tracking more
  than 256 outstanding main-frame data requests fails with `BrowserFailure`.
  The wait exposes no request
  or response headers or bodies. Snapshot metadata still describes the document.

A late response to an earlier request cannot satisfy the wait. Concurrent
requests with identical matching fields can. Timing alone cannot prove
which request the click caused. The adapter does not wait for network
inactivity or a stable DOM. Follow the event with a content check such as
`waitForText` when you need the updated page.

Each wait counts as one plan operation and shares the request deadline.
The adapter removes the observer on success, failure, timeout or cancellation.
It never retries a click. A timeout raises `BrowserTimeout` and cannot undo
an action already sent.

## Render lifecycle

- Each call starts the selected executable with its own temporary profile. The adapter closes that process
  when the call completes, times out or is cancelled.
- The snapshot includes the current document's status and repeated response headers when CDP
  reports a matching navigation. A URL set by the History API can yield a snapshot with absent
  HTTP metadata.

See the [website comparison](../../examples/browser-poc/README.md#live-website-comparison)
for observations from earlier builds.

## Upload files and collect one receipt

The development build after rc.3 adds an opt-in JVM API for local Chromium
Headless Shell. A trusted order form can accept a CSV and return a PDF in
one multipart POST. The receiver chooses the input bytes and the name and
size limit for the in-memory result.

```kotlin
import it.skrape.browser.BrowserRequest
import it.skrape.browser.cdp.BrowserFile
import it.skrape.browser.cdp.BrowserUpload
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.cdp.DownloadTarget
import it.skrape.browser.cdp.download
import it.skrape.browser.plan
import kotlin.time.Duration.Companion.seconds

suspend fun receipt(browser: CdpBackend, csv: ByteArray): BrowserFile {
    val plan = BrowserRequest("https://shop.test/form", timeout = 15.seconds).plan {
        waitForVisible("#send")
    }
    val result = browser.download(
        plan = plan,
        click = "#send",
        target = DownloadTarget("https://shop.test/receipt", "order.pdf", maxBytes = 512 * 1024),
        upload = BrowserUpload("#orders", listOf(BrowserFile("order.csv", csv))),
    )
    return result.file
}
```

Omit `upload` to click a top-level link whose GET response is an attachment.
Use an ordinary `href` without a `download` attribute. Both links and forms
must stay in the current tab, including any inherited `<base target>`.
The result includes the original document's snapshot after the click.
The adapter gives Chromium an empty 204 response after collecting the body.
The snapshot does not contain the attachment's HTTP metadata.

### Scope and limits

- Only `CdpBackend(pathToShell)` advertises `input.files@1` and
  `output.attachment@1` through `supportedFileOperations`. Blood, domBrowser,
  Playwright, Remote and all other backends are unsupported. Ordinary renders,
  the CLI, hosted services and agents gain no file operations.
- Use absolute HTTP(S) URLs without fragments or user information. Use the same
  scheme, host and port for the page and receipt. Supply the receipt URL
  exactly as Chromium sends it. The request must come from the click in the
  main frame. Redirects during collection fail. The adapter checks the plan
  before launch. Only waits and fills can precede the click. Custom headers
  and proxies are unavailable. The 64-operation cap includes the click and,
  when present, the upload. One request deadline covers the render and file
  transfer, up to 60 seconds.
- Use a named, enabled file input and a submit control in the same top-level
  form. Set `method="post"`, `enctype="multipart/form-data"` and the target
  URL as the action. Use the current browsing context and no submitter
  overrides. Upload one to four files totaling at most 4 MiB. The input
  needs `multiple` for several files. The adapter assigns memory-backed
  files, dispatches input and change events, then checks the controls and
  assigned files again before clicking once. A guard in an isolated browser
  context checks the original controls at click and submission time before
  releasing the paused request.
- File names start with an ASCII letter or digit and use at most 96 ASCII
  letters, digits, dots, underscores or hyphens. Paths, trailing dots, device
  names and duplicate upload names ignoring case are invalid.
- Require HTTP 200, `Content-Disposition: attachment`, one positive
  `Content-Length` and no transfer encoding, content encoding or range.
  The default limit is 1 MiB and the maximum is 4 MiB. Stream reads are
  bounded independently. An interrupted or invalid transfer returns no
  partial receipt. A failure, timeout or cancellation can occur after the
  server accepted the order. The adapter never retries. Reconcile the order
  with the service before deciding whether to submit again.

### Permissions and retention

Use a trusted executable and trusted pages with restricted network access.
Every script on the page can read the selected bytes and send its own
requests. The limits apply to the assigned files. For example, a page can
change the outgoing form data in a `formdata` handler after the submit event.
The destination check controls which response the adapter collects. Verify
the upload on the receiving service if its exact contents matter.

The adapter opens no input or output paths and never uses a server-supplied
filename. Chromium's normal downloads and file picker are disabled for this
call. The browser still uses its private temporary profile. Treat snapshots
and receipts as sensitive, untrusted data. A file name does not verify its
type or contents. The application owns the supplied bytes, the result and
any copies it persists. Each `file.bytes` read returns a copy. Release all
copies when done. Garbage collection does not guarantee immediate erasure.
