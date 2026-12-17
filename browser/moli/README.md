# Moli browser backend

The optional JVM module runs [Moli](https://github.com/lexmount/moli) on Java 17+.
The current source build adds `MoliBackend()`. Use a locally staged build or a
[snapshot](../../README.md#installation) containing this change.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-moli:2.0.0-SNAPSHOT")
}
```

The published `2.0.0-rc.2` artifact provides `MoliFetchBackend()` for rendering with
at most one CSS wait. That API remains available with the same limits.

```kotlin
import it.skrape.browser.htmlDocument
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
    response { htmlDocument { findFirst("article h1.ready").text } }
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
share the snapshot or failure. An explicit `render()` starts a fresh process.

Call `backend.capabilities(request.steps).validate(request)` to check a sequence
before installing Moli. Windows rejects sequences requiring CDP before any download.
Use `render` for HTML and final URL when navigation metadata may be absent.
When available, navigation includes HTTP status and repeated response headers.

## Installation and offline use

The first render downloads [Moli v1.1.31](https://github.com/lexmount/moli/releases/tag/v1.1.31)
for Linux (glibc), macOS or Windows on x86-64 or ARM64. The adapter verifies the
archive's pinned SHA-256 and caches the executable in `~/.cache/skrape.it/moli`.
Set `SKRAPE_MOLI_CACHE` or construct `MoliBackend(cacheDirectory = path)` to use
another cache. Call `prepare()` to install the runtime ahead of time. Installation
has a separate deadline.

For offline use, supply `MoliBackend(executable = path)` and the native libraries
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

For Android, iOS or Kotlin/JS clients, run Moli on a JVM server with
[`RemoteRenderer`](../remote/README.md#run-a-renderer). See the
[browser fixture comparison](../../examples/browser-poc/README.md#compare-moli-through-cdp-and-fetch)
for the local desktop tests.
