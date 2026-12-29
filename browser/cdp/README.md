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
requests. The destination check controls which response the adapter collects.
It cannot constrain arbitrary script behavior.

The adapter opens no input or output paths and never uses a server-supplied
filename. Chromium's normal downloads and file picker are disabled for this
call. The browser still uses its private temporary profile. Treat snapshots
and receipts as sensitive, untrusted data. A file name does not verify its
type or contents. The application owns the supplied bytes, the result and
any copies it persists. Each `file.bytes` read returns a copy. Release all
copies when done. Garbage collection does not guarantee immediate erasure.
