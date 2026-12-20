# Lightpanda browser backend

Run JavaScript and interact with forms on Linux or macOS (JVM 17+). Lightpanda can report HTTP metadata for a render or a single wait. Interactive runs return HTML and the final URL.

[Configure the snapshot repository](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-lightpanda:2.0.0-SNAPSHOT")
}
```

```kotlin
import it.skrape.browser.lightpanda.LightpandaBackend

val browser = LightpandaBackend()
```

Pass `browser` to `skrape(browser) { ... }` or `skrapeBlocking(browser) { ... }`.
Both entry points use the [same Actions DSL as CDP](../cdp/README.md).

On the first render, the adapter downloads Lightpanda 1.0.8 for Linux or macOS on x86-64
or ARM64, verifies the published SHA-256, and caches the executable. Installation has
a separate deadline from the page render. Servers can call `browser.prepare()` at startup.
The default cache is
`~/.cache/skrape.it/lightpanda`. Set `SKRAPE_LIGHTPANDA_CACHE` or pass
`LightpandaBackend(cacheDirectory = path)` to use a different cache.

For offline deployment, package the verified executable and pass
`LightpandaBackend(Path.of("/opt/lightpanda"))`. Use a binary for the target OS and
architecture. The Linux releases require a compatible glibc.
[Release binaries and checksums](https://github.com/lightpanda-io/browser/releases/expanded_assets/1.0.8)
· [Upstream licensing](https://github.com/lightpanda-io/browser/blob/1.0.8/LICENSING.md)

## Proxy support

Set `proxy = "http://localhost:8080"` inside `request { … }` for HTTP or HTTPS
destinations. Lightpanda 1.0.8 accepts [`--http-proxy`](https://lightpanda.io/docs/guides/configure-a-proxy)
in both `fetch` and interactive `run` mode, verified on macOS ARM64. A supplied executable
must support that flag in the selected mode. The adapter clears `NO_PROXY` and `no_proxy` in the child process
when a proxy is selected. Runtime downloads use their existing connection.

Use an anonymous or IP-authorized HTTP proxy. The CLI accepts credentials in command
arguments, which could expose them to process inspection. The adapter rejects credentials,
SOCKS5, CONNECT headers and origin-scoped custom headers before installation or launch.

## Render lifecycle

- Each call starts a separate Lightpanda process with telemetry disabled. The adapter closes
  that process when the call completes, times out or is cancelled.
- Rendering with zero actions or one selector wait returns HTTP status and headers. Interactive
  calls use the Lightpanda script runner and return the final HTML and URL.
- Selector actions target the top-level document. Lightpanda works for ordinary DOM and form
  workflows. Check your target pages for platform features such as WebGL and shadow DOM.
  [Website comparison](../../examples/browser-poc/README.md#live-website-comparison)
