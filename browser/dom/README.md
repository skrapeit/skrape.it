# domBrowser — a headless browser for Kotlin

Run JavaScript, fill a form or click a button, then read the updated page with the same
[extractors](../../docs/2.0/extractors.md) you use for saved HTML. skrape{it} bundles its
HTML parser, a DOM implementation and QuickJS-NG in an isolated native worker.
There is no browser to install or download at first use.

Use [HTTP](../../docs/2.0/fetch.md) if the response already contains your data. Use
[Chromium](../playwright/README.md) for precise layout, WebGL or full browser compatibility.
domBrowser returns HTML and optional style and geometry estimates. It does not paint screenshots.

## Supported hosts

| Target | Available implementation |
| --- | --- |
| JVM 17+ on glibc Linux x64 and ARM64 | Bundled QuickJS-NG. Requires Linux seccomp with thread synchronization. |
| JVM 17+ on macOS 14+ ARM64 | Bundled QuickJS-NG. Requires `/usr/bin/sandbox-exec`. |
| Other JVMs, Android, iOS ARM64 and simulator ARM64, Kotlin/JS | Shared session, policies and ports. Provide a renderer and single-hop transport. For on-device browser rendering see [WebView](../webview/README.md). |

The factory extracts a checksum-verified executable into an owner-only directory
under `java.io.tmpdir`. That filesystem must allow execution. Missing platform support
or failed isolation aborts rendering. There is no fallback to unsandboxed evaluation.
The JVM uses the existing HTTP fetcher and coroutines. The worker contains Kotlin/Native,
a TypeScript DOM adapter compiled to JavaScript and a C bridge to QuickJS-NG 0.18.0.

## Read tomorrow’s showtimes

[Configure the snapshot repository](../../docs/2.0/install.md) and add the dependency to
your JVM project or KMP `jvmMain.dependencies`.

```kotlin
implementation("it.skrape:skrapeit-browser-dom:2.0.0-SNAPSHOT")
```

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

Reuse the backend to share the concurrency limit. Each render starts with a fresh session.
`response` and `extract` share a snapshot. Explicitly calling `render()` repeats the actions.
Actions can reach open shadow roots. Extraction sees the serialized light DOM.

- For supplied HTML, `browser.renderHtml(html)` runs scripts offline. Use
  [`DomPageSession`](reference.md#interact-with-an-offline-page) to keep one document open across clicks.
- By default page scripts get same-origin GET access. For CDNs and cross-origin APIs,
  [review the resource policies](reference.md#browser-resource-policy). Only trusted pages
  should get write access. Restrict destinations with `allowUrl` and network controls.
- [Inspect a trace](reference.md#inspect-a-render) to diagnose missing data, redirects or script errors.
  Keep traces private. For hosted jobs, [Cloud](https://docs.skrape.it/cloud) applies its own network limits.

[Supported Web APIs](reference.md#what-runs) · [Layout and previews](reference.md#styles-and-geometry) · [Custom renderers and tests](reference.md#adapters-and-testing)
