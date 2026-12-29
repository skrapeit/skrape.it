# skrape{it} Browser

**A headless browser in one Kotlin dependency.** skrape{it} Browser runs the page’s
JavaScript, fills forms and clicks buttons on your machine or server. It renders
the page itself, without driving an installed browser or connecting to a service.
No Chromium, driver or browser download on first run.

[Supported hosts](#supported-hosts) · [Try a click](../../docs/2.0/recipes/javascript.md) · [Compare engines](../../docs/2.0/browser.md) · [Browser reference](reference.md)

For trusted HTML across all 17 QuickJS targets, see the separate
[portable source build](portable/README.md). It supports offline DOM changes
and actions. It does not provide the JVM worker’s process isolation.

## Run JavaScript offline

On a [supported Linux server or Apple Silicon Mac](#supported-hosts), configure
[Maven Central](../../docs/2.0/install.md#gradle) and add this to your JVM
dependencies or KMP `jvmMain.dependencies`.

```kotlin
implementation("it.skrape:skrapeit-browser-dom:2.0.0-rc.3")
```

The cinema sends an empty list. Its script adds the screening. Paste this into
`Main.kt` to read the time the script creates.

```kotlin
import it.skrape.browser.dom.domBrowser
import it.skrape.core.htmlDocument

suspend fun main() {
    val page = domBrowser().renderHtml("""
        <ul id="shows"></ul>
        <script>
          document.querySelector('#shows').innerHTML = '<li><time>18:30</time></li>'
        </script>
    """)
    val times = htmlDocument(page) { "#shows time" { eachText } }
    println(times) // [18:30]
}
```

Once Gradle has resolved the dependency, even the first run works offline.
The JVM package includes the native executable. skrape{it} starts it automatically
in a separate, isolated process. [See how a document runs](reference.md#how-a-document-runs).

## Supported hosts

| Target | Available implementation |
| --- | --- |
| JVM 17+ on glibc Linux x64 and ARM64 | Bundled browser. Requires Linux seccomp with thread synchronization. |
| JVM 17+ on macOS 14+ ARM64 | Bundled browser. Requires `/usr/bin/sandbox-exec`. |
| Other JVMs, Android, iOS ARM64 and simulator ARM64, Kotlin/JS | Shared session, policies and ports. Provide a renderer and single-hop transport. For on-device browser rendering see [WebView](../webview/README.md). |

The JVM needs a writable `java.io.tmpdir` that allows execution. Rendering stops if
the host cannot isolate the process. For Android and iOS, use [on-device WebViews](../webview/README.md)
or [run the browser on your server](../remote/README.md). [Compare KMP targets](../../docs/2.0/install.md#packages-and-targets).

Use [HTTP](../../docs/2.0/fetch.md) when the initial response includes the data.
For pages that rely on precise layout, WebGL or other [unsupported APIs](reference.md#what-runs),
keep the extractor and choose Chromium through [Playwright](../playwright/README.md)
or [direct CDP](../cdp/README.md).

## Read tomorrow’s showtimes

This cinema initially shows today’s times. A click changes the list. Waiting for the
new day avoids reading stale times. The last selector skips sold-out screenings.

```kotlin
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.extract
import it.skrape.browser.skrape
import it.skrape.selects.html5.time

private val browser = domBrowser(parallelism = 4)

suspend fun tomorrow(listing: String) = skrape(browser) {
    request {
        url = listing
        actions {
            click("#tomorrow")
            waitFor("#shows[data-day=tomorrow]")
        }
    }
    extract { "#shows li:not(.sold-out)" { time { eachText } } }
}
```

The [runnable fixture](src/jvmTest/kotlin/it/skrape/browser/dom/ShowtimesTest.kt) starts at
`14:00`, adds shows at `18:30` and `21:00` and marks the late one sold out.
The extractor returns `[18:30]`. From a checkout with [workers built](reference.md#adapters-and-testing), run

```sh
./gradlew :browser:dom:jvmTest -PdomTests=true --tests '*ShowtimesTest'
```

## Sessions and network access

### Sharing a domBrowser() instance

Create one backend to share the concurrency limit across requests. Each render starts with a fresh session.
`response` and `extract` share a snapshot. Explicitly calling `render()` repeats the actions.
Actions can reach open shadow roots. Extraction sees the serialized light DOM.

### Give a heavy page more time

If a trace shows interrupted scripts or a QuickJS heap limit, try a separate JVM backend
for that feed. Keep concurrency low when each document can use more memory.

```kotlin
import it.skrape.browser.dom.DomResourceProfile
import it.skrape.browser.dom.domBrowser

private val largePages = domBrowser(profile = DomResourceProfile.EXTENDED, parallelism = 2)
```

[Compare the limits](reference.md#execution-profiles) before changing the default for a workload.
Use [`renderWithProfile`](reference.md#measure-one-render) on the bundled JVM renderer
to measure the cost of a page and check which resources the result depends on.

### Control scripts and inspect requests

- For supplied HTML, `browser.renderHtml(html)` runs scripts offline. Use
  [`DomPageSession`](reference.md#interact-with-an-offline-page) to keep one document open across clicks.
  Snapshots are stable. [Visual previews, layout and animation](reference.md#experimental-jvm-apis)
  use `@ExperimentalDomBrowserApi`.
- By default page scripts get same-origin GET access. For CDNs and cross-origin APIs,
  [review the resource policies](reference.md#browser-resource-policy). Only trusted pages
  should get write access. Restrict destinations with `allowUrl` and network controls.
- [Inspect a trace](reference.md#inspect-a-render) to diagnose missing data, redirects or script errors.
  Keep traces private. For hosted jobs, [Cloud](https://docs.skrape.it/cloud) applies its own network limits.
- [Replay a trusted fixture](reference.md#replay-a-trusted-fixture) to exercise recorded scripts
  and GET responses after shutting down the source server.

[Supported Web APIs](reference.md#what-runs) · [Layout and previews](reference.md#styles-and-geometry) · [Custom renderers and tests](reference.md#adapters-and-testing)
