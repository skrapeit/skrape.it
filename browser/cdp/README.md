# Direct Chromium CDP backend

Launch your own Chromium Headless Shell and drive it through the Chrome DevTools Protocol
on Linux or macOS (JVM 17+). Choose this when you manage the executable and need real
keyboard and mouse input. [Playwright](../playwright/README.md) can provision Chromium
for you. [skrape{it} Browser](../dom/README.md) ships with its own renderer.

[Configure Maven Central](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
dependencies {
    implementation("it.skrape:skrapeit-browser-cdp:2.0.0-rc.3")
}
```

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.Key
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.extract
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
    extract { "#firstHeading" { text } }
}
```

Provide a Chromium Headless Shell for the target OS and architecture. The test suite
uses the Chromium version pinned by the [Playwright module](../playwright/README.md#provision-chromium).
Its installer can prepare Chromium during the build. Copy the complete Headless Shell
directory into the deployment and include Chromium's native libraries in your Linux image.
The application depends only on the CDP adapter. Chromium uses its sandbox and talks to the
adapter over a private process pipe.
[Chromium DevTools pipe](https://chromium.googlesource.com/chromium/src/+/main/content/browser/devtools/devtools_pipe_handler.cc)

## Proxy and request headers

```kotlin
val title = skrapeBlocking(browser) {
    request {
        url = productUrl
        proxy {
            host = gatewayHost
            port = gatewayPort
            username = gatewayUser
            password = gatewayPassword
        }
        headers { "Accept-Language" to "de-DE" }
        actions { waitFor("#products") }
    }
    extract { titleText }
}
```

Each Chromium process uses the selected proxy for the whole render, including redirects,
subresources and interactions. Use `proxy = "http://localhost:8080"` for an anonymous HTTP
proxy or `proxy = "socks5://localhost:1080"` for anonymous SOCKS5. With an explicit proxy,
local destinations also use it. Chromium's [implicit bypass rules](https://chromium.googlesource.com/chromium/src/+/main/net/docs/proxy.md)
would otherwise send them directly.

The adapter answers HTTP proxy challenges over the private DevTools pipe and only for
that endpoint. Credentials stay out of process arguments. Origin headers apply to the
initial scheme, host and effective port. The adapter checks this scope again on every
redirect. Authenticated SOCKS5 and custom CONNECT headers are rejected before launch.

## CSS actions and shadow roots

In the development build after 2.0.0-rc.3, `waitFor`, `fill` and `click` first look for a match
in the top-level document. If there is none, they search open shadow roots one level at a time,
in host order. Each root evaluates the entire CSS selector independently. For a button inside a
component, use `click("#apply")`. A descendant selector such as `"shop-filter #apply"` cannot cross
the shadow boundary. Closed roots and iframe documents stay outside the search.

Fill targets text inputs or textareas. Clicks wait for the element's bounds to match across two
animation frames, verify it is still the first match and check its center in the element's own
root. When the browser exposes Web Animations, clicks also wait for finite transform
animations on the target, including their start delay. Paused animations and unrelated
effects such as opacity do not require a separate wait. A covered center fails the click.
Searches and stability checks share the render deadline. The adapter sends one mouse press and
release and never retries the click. Use `waitFor` to check the resulting state or destination page.

The snapshot still serializes the light DOM. A successful `waitFor("#apply")` inside a component
does not make the button available to HTML extractors. Extract a result the page exposes in the
light DOM, such as a filter summary or a new product price.

## Render lifecycle

- Each call starts Chromium with its own temporary profile. The adapter closes that process
  when the call completes, times out or is cancelled.
- The snapshot includes the current document's status and repeated response headers when CDP
  reports a matching navigation. A URL set by the History API can yield a snapshot with absent
  HTTP metadata.

See the [website comparison](../../examples/browser-poc/README.md#live-website-comparison)
for observations from earlier builds.
