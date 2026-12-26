# Moli browser backend

The optional JVM module runs the [Moli](https://github.com/lexmount/moli)
headless browser on Java 17 or newer. [Configure Maven Central](../../docs/2.0/install.md)
and keep all skrape{it} modules on the same version.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-moli:2.0.0-rc.3")
}
```

The published `2.0.0-rc.2` artifact provides `MoliFetchBackend()` for rendering with
at most one CSS wait. That API remains available with the same limits.

```kotlin
import it.skrape.browser.extract
import it.skrape.browser.moli.MoliBackend
import it.skrape.browser.skrape

suspend fun articleTitle(pageUrl: String): String = skrape(MoliBackend()) {
    request {
        url = pageUrl
        actions {
            waitFor("article h1")
            javascript("document.querySelector('article h1').classList.add('ready')")
        }
    }
    extract { "article h1.ready" { text } }
}
```

## How Moli runs a request

Moli runs page-authored JavaScript in both modes. The adapter inspects the full
action list before navigation and uses one Moli process per render.

| Requested steps | Mode | Hosts | HTTP metadata on success |
| --- | --- | --- | --- |
| No steps or one `waitFor` | Fetch | Linux, macOS, Windows | Guaranteed |
| One `javascript`, optionally preceded by one `waitFor` | Fetch with `--eval-file -` | Linux, macOS, Windows | Guaranteed |
| Any other sequence, including `fill`, `click`, `press`, repeated waits or a wait after a script | CDP | Linux, macOS | Conditional on a matching document response |

Fetch captures the DOM after `DOMContentLoaded` and the requested steps.
A script goes through stdin. Both modes await asynchronous JavaScript actions.
Use a subsequent `waitFor` to observe a change scheduled by the page.

On Linux and macOS, replace the actions above with a form interaction such as

```kotlin
actions {
    fill("input[name=q]", "Kotlin")
    click("button[type=submit]")
    waitFor("#results")
}
```

The CDP adapter starts the same executable with `serve --remote-debugging-pipe --lazy`.
It uses a private pipe and requires no Chromium installation or listening port.
All steps share the page state and the request deadline. The adapter never
replays a request in another mode. Subsequent `response` and `extract` calls
share the snapshot or failure. An explicit `backend.render(request)` starts a fresh process.

Call `backend.capabilities(request.steps).validate(request)` to check a sequence
before installing Moli. Windows rejects sequences requiring CDP before any download.
Use `render` for HTML and the final URL when navigation metadata may be absent.
When available, navigation includes HTTP status and repeated response headers.

## Installation and offline use

By default, the first render downloads [Moli v1.1.34](https://github.com/lexmount/moli/releases/tag/v1.1.34)
for Linux (glibc), macOS or Windows on x86-64 or ARM64. The adapter caches the
executable in `~/.cache/skrape.it/moli`. Set `SKRAPE_MOLI_CACHE` or construct
`MoliBackend(cacheDirectory = path)` to use another cache. Call `prepare()` to
install the runtime ahead of time. Installation has a separate deadline.

To start offline with an empty cache, package the original release archive as a
JVM resource. For example, a KMP app targeting Linux x86-64 can include

```text
src/jvmMain/resources/it/skrape/moli/1.1.34/moli-x86_64-unknown-linux-gnu.tar.gz
```

For a JVM project use `src/main/resources`. A separate JAR on the runtime
classpath can supply the same resource. Include only the platforms you deploy
and keep the upstream file names and license notices. When the cache is empty,
`MoliBackend()` looks for the matching archive before downloading it. Both paths
verify the pinned SHA-256. A damaged bundle fails without a network retry.

You can also supply `MoliBackend(executable = path)` and the native libraries
required by that build. The executable must support the selected mode and flags.

CI checks archive selection for all six OS and architecture combinations and
runs the browser fixtures on Linux x86-64, Windows x86-64 and macOS ARM64.

## Proxy support

Set `proxy = "http://localhost:8080"` or `proxy = "socks5://localhost:1080"`
inside `request { … }` to use an anonymous or IP-authorized proxy in either mode.
The adapter passes `--http-proxy` to Moli and clears `NO_PROXY` and `no_proxy`
in the child process. The proxy applies to the page and its loaded resources.
Runtime downloads use their existing connection.

The adapter rejects credentials before provisioning to avoid exposing them in process
arguments. Custom CONNECT headers and origin-scoped request headers are also unsupported.

## Kotlin Multiplatform preview

The [local KMP build](MOBILE.md) adds Android API 28+ and iOS ARM64 to the JVM adapter.
A [standalone consumer](../../examples/published-kmp/moli) uses `moliBrowser()` from
`commonMain` with one Gradle dependency. Mobile builds embed the engine and exchange
CDP commands in memory. The published release still targets the JVM.

For released Android, iOS or Kotlin/JS clients, run Moli on a JVM server with
[`RemoteRenderer`](../remote/README.md#run-a-renderer). See the
[browser fixture comparison](../../examples/browser-poc/README.md#compare-moli-through-cdp-and-fetch)
for the local desktop tests.
