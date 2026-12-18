# Scripted browser

Extract a page after JavaScript runs with the skrape{it} browser DSL. The JVM artifact
includes QuickJS-NG and a small native renderer built around the skrape{it} HTML parser.
There is no browser installation, driver, runtime download or background server.

## Get started

Use the version of skrape{it} that includes this module. In a multiplatform project put
the dependency in `jvmMain` to use the factory, or in `commonMain` to implement a renderer.

```kotlin
implementation("it.skrape:skrapeit-browser-scripted:$skrapeitVersion")
```

```kotlin
import it.skrape.browser.extract
import it.skrape.browser.scripted.scriptedBrowser
import it.skrape.browser.skrape

private val browser = scriptedBrowser(parallelism = 4)

suspend fun title(page: String): String = skrape(browser) {
    request {
        url = page
        actions { waitFor("h1") }
    }
    extract { titleText }
}

suspend fun example(): String = browser.renderHtml(
    """<body><script>document.write('<b>ready</b>')</script>""",
)
```

Reuse the backend to share the concurrency limit. Each render starts with an empty
session. `renderHtml` disables network access. The ordinary parser never executes scripts.

| Target | Available implementation |
| --- | --- |
| JVM 17+ on glibc Linux x64 and ARM64 | Bundled QuickJS-NG. Requires Linux seccomp with thread synchronization. |
| JVM 17+ on macOS 14+ ARM64 | Bundled QuickJS-NG. Select `ScriptEngine.JAVA_SCRIPT_CORE` for the system engine. Requires `/usr/bin/sandbox-exec`. |
| Other JVMs, Android, iOS ARM64 and simulator ARM64, Kotlin/JS | Shared session, policies and ports. Provide a renderer and single-hop transport. For on-device browser rendering see [WebView](../webview/README.md). |

The factory extracts a checksum-verified executable into an owner-only directory
under `java.io.tmpdir`. That filesystem must allow execution. Missing platform support
or failed isolation aborts rendering. There is no fallback to unsandboxed evaluation.
The JVM uses the existing HTTP fetcher and coroutines. The worker contains Kotlin/Native,
a JavaScript DOM adapter and a C bridge to QuickJS-NG 0.18.0. It is not pure Kotlin.

## What runs

* The parser suspends for scripts, applies DOM changes and resumes at the insertion
  point. This supports nested `document.write`, external scripts and, in QuickJS-NG,
  URL-based module imports.
* The host implements a subset of DOM queries, mutations, events, promises,
  virtual timers and GET requests. `waitFor` advances pending work for a bounded
  interval and checks the selector. Deferred and async scripts run in a deterministic
  queue. Page script errors can leave a partial DOM. Failed explicit actions fail the call.
* Fill, click, press Enter and JavaScript use the existing actions DSL. Navigation
  supports same-origin links and simple GET forms. The returned HTML is a light DOM
  snapshot. Navigation metadata is conditional on a matching document response.
* For layout, CSS visibility, full form semantics, browser security policies, service
  workers or complex web applications, use [Chromium](../playwright/README.md).
  The scripted tree tests cover six parser cases, not the whole browser platform.

## Network and isolation

Use trusted starting URLs. The parent performs HTTP requests, checks `allowUrl` on
each hop, and keeps session cookies host-scoped. The default allows HTTP(S) page
destinations, including redirects. Script resources are same-origin unless explicitly
allowed. `allowExternalResource` grants **read access** to those URLs, including to
page scripts. Only grant it to trusted content. Initial request credentials and
headers are scoped to the initial origin. There is no full CORS, CSP or SameSite
implementation. An application accepting arbitrary URLs needs its own egress
controls, including IP and DNS checks and transport-level response limits.

```kotlin
val site = scriptedBrowser(
    allowUrl = { it.startsWith("https://example.org/") || it == "https://cdn.example.org/app.js" },
    allowExternalResource = { it == "https://cdn.example.org/app.js" },
)
```

A fresh process handles each document. The parent limits concurrent processes
(default eight per renderer), enforces a session deadline and kills the worker on
cancellation. On Linux the worker installs a syscall filter before reading the
document. macOS applies a sandbox profile at launch. Workers cannot open network
connections. The session allows 64 actions, eight documents, ten hops per navigation
and 144 requests. The parent checks decoded responses after transport buffering
(4 MiB each and 16 MiB total in UTF-8). The serialized reply including diagnostics
must fit in 4 MiB. These limits do not bound the JVM heap or total process RSS.

## Adapters and testing

`ScriptedBackend` in `commonMain` accepts a `ScriptRenderer` and a suspending
`(Request) -> SkrapeResponse`. The transport must disable automatic redirects,
honour the proxy and deadline, and return a single response. The renderer gets
document-scoped `DocumentServices` for resources and cookies. A `ScriptNavigation`
reports how many actions completed before a new GET. See [the portable tests](src/commonTest/kotlin/it/skrape/browser/scripted/ScriptedBackendTest.kt)
for examples without a network or JavaScript runtime.

Inside the worker a `JavaScriptEngine` opens a page-local `JavaScriptRealm`.
The host owns the parser and DOM handles. Engine adapters only evaluate scripts,
dispatch calls and release the realm. The JVM and native tests exercise host policy
using a fake engine. The macOS test suite runs the six scripted WPT cases with both
real engines. The JVM browser contracts also run against HtmlUnit.

```sh
# Portable tests without native resources
./gradlew :browser:scripted:jvmTest :browser:scripted:jsNodeTest

# Release builders on Apple Silicon with Xcode, JDK 25 and the Android SDK
bash browser/scripted/worker/build.sh
./gradlew :browser:scripted:jvmTest -PscriptedTests=true
```

The release script verifies the upstream archive digest and license before cross-compiling
the workers. See the [QuickJS license](worker/QUICKJS-LICENSE), [WPT license](worker/WPT-LICENSE.md)
and [parser notices](../../html-parser/src/commonMain/resources/META-INF/skrapeit-html-parser/THIRD-PARTY-NOTICES.txt).
When upgrading Kotlin/Native, check the toolchain and sysroot names in `worker/build.sh`.
