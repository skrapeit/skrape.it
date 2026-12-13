# Playwright browser backend

Use the optional JVM artifact with Java 17 or newer. It implements the same `BrowserBackend` interface as HtmlUnit.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-playwright:2.0.0")
}
```

```kotlin
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.browser.playwright.PlaywrightBackend
import it.skrape.browser.skrape

suspend fun wikipediaTitle(): String = skrape(PlaywrightBackend()) {
    request {
        url = "https://www.wikipedia.org/"
        timeoutMillis = 15_000
        actions {
            waitFor("#searchInput")
            fill("#searchInput", "Kotlin (programming language)")
            press(Key.Enter)
            waitFor("#firstHeading")
        }
    }
    response { htmlDocument { findFirst("#firstHeading").text } }
}
```

For blocking JVM callers, use `skrapeBlocking(PlaywrightBackend()) { ... }`.

## Provision Chromium

Install the matching Chromium Headless Shell once when you build or prepare your deployment.
From this repository, the installer uses the same Playwright dependency as the backend.

```sh
export PLAYWRIGHT_BROWSERS_PATH="$PWD/build/playwright-browsers"
./gradlew :browser:playwright:installChromium
```

For a consumer that already has the backend and its runtime dependencies on its classpath,
invoke `com.microsoft.playwright.CLI install --only-shell chromium` on that classpath.
Use the same `PLAYWRIGHT_BROWSERS_PATH` when you run your application. Offline deployments
can copy the prepared directory to a machine with the same OS, architecture and compatible
system libraries. You can also supply a compatible executable via `PlaywrightBackend(Path.of(...))`.
Repeat provisioning when the Playwright version changes. [Playwright browser management](https://playwright.dev/java/docs/browsers)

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
