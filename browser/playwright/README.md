# Playwright browser backend

Use Playwright on JVM 17+ when the page depends on Chromium’s layout or JavaScript APIs.
The adapter provisions [Headless Chromium](https://playwright.dev/java/docs/browsers) on first use.
For a bundled renderer with no separate browser download, try [skrape{it} Browser](../dom/README.md).

[Configure the snapshot repository](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-playwright:2.0.0-SNAPSHOT")
}
```

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.Key
import it.skrape.browser.extract
import it.skrape.browser.playwright.PlaywrightBackend
import it.skrape.browser.skrape

suspend fun wikipediaTitle(): String = skrape(PlaywrightBackend()) {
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

For blocking JVM callers, use `skrapeBlocking(PlaywrightBackend()) { ... }`.

## Proxies and page headers

Select the proxy on each request. Chromium routes the initial navigation, redirects,
resources, JavaScript requests and subsequent actions through the same browser context.
Installation uses its own network settings.

```kotlin
request {
    url = productUrl
    proxy {
        host = proxyHost
        port = proxyPort
        username = proxyUser
        password = proxyPassword
    }
    headers { "Accept-Language" to "de-DE" }
    actions { waitFor(".products") }
}
```

An anonymous gateway also accepts `proxy = "http://localhost:8080"` or
`proxy = "socks5://localhost:1080"`. Chromium resolves SOCKS5 destination names
through the proxy. The backend rejects authenticated SOCKS5 and custom CONNECT headers
before provisioning Chromium.

Page headers apply only to requests on the initial scheme, host and effective port.
The backend checks each redirect hop via Chromium's Fetch domain. Requests from
separate targets such as service workers can fall outside this page-level interception.
Keep proxy credentials in the proxy block and use a trusted connection to an HTTP gateway.
See the [shared proxy guide](../../docs/decisions/0003-request-proxies.md).

## Provision Chromium

The Java dependency includes the Playwright driver and its Node runtime. On the first render,
`PlaywrightBackend()` runs Playwright's installer for the matching Chromium Headless Shell
and reuses the result from Playwright's browser cache. Installation has a separate deadline
from the page render. Servers can call `backend.prepare()` before accepting render requests.
Set `PLAYWRIGHT_BROWSERS_PATH` to choose the cache directory.
[Playwright browser management](https://playwright.dev/java/docs/browsers)

For an offline deployment, provision that cache at build time.

```sh
export PLAYWRIGHT_BROWSERS_PATH="$PWD/build/playwright-browsers"
./gradlew :browser:playwright:installChromium
```

For a consumer that already has the backend and its runtime dependencies on its classpath,
invoke `com.microsoft.playwright.CLI install --only-shell chromium` on that classpath.
At runtime, point `PLAYWRIGHT_BROWSERS_PATH` to the prepared cache and use
`PlaywrightBackend(downloadIfMissing = false)` or set `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1`.
You can also supply a compatible executable via `PlaywrightBackend(Path.of(...))`.
Prepare a matching runtime when the Playwright version changes.

On Linux, use the [container example](../../examples/playwright-jvm/README.md) to install
the browser and its system libraries during the image build. For a native Linux deployment,
Playwright's CLI also supports `install-deps chromium`. Rendering uses the provisioned
runtime and enables Chromium's sandbox. Startup failures include instructions to check the
binary and its system dependencies. [Playwright Linux and Docker setup](https://playwright.dev/java/docs/docker)

## Rendering contract

- Each call owns a fresh Chromium process and browser context. Actions target its original
  top-level page. Use `waitFor` with a selector on the destination page after a form submission or
  an asynchronous navigation. Use an application-level concurrency limit if you submit many jobs.
- `BrowserSnapshot.html` and `url` describe the resulting page. When the adapter finds the
  HTTP response for that URL, `navigation` contains its response URL, status and repeated headers.
  A new URL set by the History API can yield a snapshot with absent HTTP metadata.
- Navigation and Actions share the request deadline. A timeout is reported as `BrowserTimeout`.
  Driver failures are reported as `BrowserFailure`. Cancellation interrupts Playwright's active
  calls. Driver initialization and cleanup finish on the worker thread so the request can close
  the browser, context and driver it opened.
- JavaScript statements run in the current document. Use `waitFor` to observe DOM effects
  scheduled by an asynchronous script. The adapter returns the resulting HTML and URL.

The same suite exercises the API on a local fixture, including form submission, response
metadata, concurrent requests, timeout and process cleanup.

```sh
./gradlew :browser:playwright:test -PplaywrightTests=true
```

To add another engine, implement [`BrowserBackend`](../src/commonMain/kotlin/it/skrape/browser/BrowserBackend.kt)
in an optional module that depends on `skrapeit-browser`. Expose the resulting DOM and URL
as a `BrowserSnapshot`. Provide navigation metadata when the engine can identify the HTTP
response, and report unsupported actions with a clear error. Both DSL entry points take
the same interface.
