# Direct Chromium CDP backend

Use the optional JVM artifact with Java 17 or newer on Linux or macOS.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-cdp:2.0.0")
}
```

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.Key
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.htmlDocument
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
    response { htmlDocument { findFirst("#firstHeading").text } }
}
```

Provide a Chromium Headless Shell for the target OS and architecture. The test suite
uses the Chromium version pinned by the [Playwright module](../playwright/README.md#provision-chromium).
Its installer can prepare Chromium during the build. Copy the complete Headless Shell
directory into the deployment and include Chromium's native libraries in your Linux image.
The application depends only on the CDP adapter. Chromium uses its sandbox and talks to the
adapter over a private process pipe.
[Chromium DevTools pipe](https://chromium.googlesource.com/chromium/src/+/main/content/browser/devtools/devtools_pipe_handler.cc)

- Each call starts Chromium with its own temporary profile. The adapter closes that process
  when the call completes, times out or is cancelled.
- Selectors are CSS selectors in the top-level document. Clicks use the element's center and
  fail when that point is covered. Fill targets text inputs or textareas. Use `waitFor` on
  the destination page after actions that trigger a navigation.
- The snapshot includes the current document's status and repeated response headers when CDP
  reports a matching navigation. A URL set by the History API can yield a snapshot with absent
  HTTP metadata.

Playwright is the more capable choice for locators across open shadow roots and interaction
with moving elements. See the [website comparison](../../examples/browser-poc/README.md#live-website-comparison)
for the observed behavior on real sites.
