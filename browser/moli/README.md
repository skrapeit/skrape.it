# Moli fetch backend

Use the optional JVM artifact with Java 17 or newer. The adapter runs the
[Moli](https://github.com/lexmount/moli) headless browser to render pages before
skrape{it} parses them.

[Configure the snapshot repository](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-moli:2.0.0-SNAPSHOT")
}
```

```kotlin
import it.skrape.browser.extract
import it.skrape.browser.moli.MoliFetchBackend
import it.skrape.browser.skrape

suspend fun articleTitle(pageUrl: String): String = skrape(MoliFetchBackend()) {
    request {
        url = pageUrl
        actions { waitFor("article h1") }
    }
    extract { "article h1" { text } }
}
```

The first render downloads [Moli v1.1.31](https://github.com/lexmount/moli/releases/tag/v1.1.31)
for Linux (glibc), macOS or Windows on x86-64 or ARM64. The adapter verifies the
archive's pinned SHA-256 and caches the executable in `~/.cache/skrape.it/moli`.
Set `SKRAPE_MOLI_CACHE` or construct `MoliFetchBackend(cacheDirectory = path)`
to use a different cache. Call `prepare()` to install the runtime before
serving requests. Navigation and the optional selector wait share the request
deadline. Installation has a separate deadline.

CI checks archive selection for all six OS and architecture combinations.
It runs the browser tests on Linux x86-64, Windows x86-64 and macOS ARM64.

For an offline deployment, provision the binary yourself and pass it to
`MoliFetchBackend(executable = path)`. Include any native libraries required
by the upstream build on your target system.

## Proxy support

Set `proxy = "http://localhost:8080"` or `proxy = "socks5://localhost:1080"`
inside `request { … }` to route HTTP and HTTPS destinations through an anonymous
or IP-authorized gateway. Moli v1.1.31 accepts both schemes via `fetch --http-proxy`,
verified on macOS ARM64 with the managed binary and a supplied executable path.
A supplied executable must implement the same flag. Moli resolves SOCKS5 destinations
at the proxy. The adapter clears `NO_PROXY` and `no_proxy` in the child process when a
proxy is selected. Proxy selection applies to the page and its loaded resources.
Runtime downloads use their existing connection.

The adapter rejects credentials before provisioning to avoid exposing them in process
arguments. Custom CONNECT headers and origin-scoped request headers are also unsupported.

## Render lifecycle

Each render starts a separate Moli process and returns HTML, final URL, HTTP
status and response headers, including repeated headers. It captures the DOM
after `DOMContentLoaded` by default. Use one `waitFor` to capture a DOM change
that happens later. For multiple actions, form interactions or arbitrary page
JavaScript, use an interactive [browser backend](../../docs/2.0/browser.md).

Use Moli on a JVM server with [`RemoteRenderer`](../remote/README.md#run-a-renderer)
to render pages for Android, iOS or Kotlin/JS clients. The
[browser fixture comparison](../../examples/browser-poc/README.md#compare-moli-through-cdp-and-fetch)
also exercises Moli through the direct CDP adapter.
