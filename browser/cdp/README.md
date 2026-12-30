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

## Render lifecycle

- Each call starts the selected executable with its own temporary profile. The adapter closes that process
  when the call completes, times out or is cancelled.
- The snapshot includes the current document's status and repeated response headers when CDP
  reports a matching navigation. A URL set by the History API can yield a snapshot with absent
  HTTP metadata.

See the [website comparison](../../examples/browser-poc/README.md#live-website-comparison)
for observations from earlier builds.
