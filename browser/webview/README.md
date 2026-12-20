# Local browser rendering on Android and iOS

The optional `it.skrape:skrapeit-browser-webview` module uses the device's web engine. Both backends
create a WebView on the main thread, keep it outside the visible view hierarchy, and dispose
of it after rendering. The page loads directly on the device.

[Share a cinema scraper between Android and iOS](../../docs/2.0/recipes/mobile.md) · [Configure the snapshot repository](../../docs/2.0/install.md) and keep all modules on the same version.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:skrapeit-browser-webview:2.0.0-SNAPSHOT")
}
```

In `androidMain`, create `it.skrape.browser.webview.AndroidWebViewBackend(context)`.
The Android artifact declares the `INTERNET` permission. On iOS, create
`it.skrape.browser.webview.WkWebViewBackend()` in `iosMain`.

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.BrowserBackend
import it.skrape.browser.extract
import it.skrape.browser.skrape

suspend fun lookUp(backend: BrowserBackend, portal: String): String = skrape(backend) {
    request {
        url = portal
        timeout = 15.seconds
        actions {
            waitFor("input[name=q]")
            fill("input[name=q]", "Kotlin")
            click("button[type=submit]")
            waitFor("#result")
        }
    }
    extract { "#result" { text } }
}
```

Both backends support CSS waits, DOM input, clicks and `javascript("…")` as a JavaScript
string action. Use a selector on the destination page after actions that trigger a navigation.
The WebView generates DOM input events and supports form submission via `click`.
It rejects keyboard actions before loading the page.

Android uses the app's WebView storage and can return HTTP metadata for main-document
HTTP errors. WKWebView creates an in-memory data store per render and returns navigation
metadata when WebKit reports a matching HTTP response. Both platforms apply the app's
network security policy. Use HTTPS for deployed pages.

Rendering uses the app's execution time. Scheduling while the app is backgrounded or
suspended follows the operating system's background execution rules.
[Android WebView](https://developer.android.com/reference/android/webkit/WebView)
· [Android background execution](https://developer.android.com/about/versions/oreo/background)
· [WKWebView](https://developer.apple.com/documentation/webkit/wkwebview)
· [iOS background execution](https://developer.apple.com/documentation/uikit/extending-your-app-s-background-execution-time)

The [Android instrumentation and iOS simulator fixtures](../../examples/browser-poc/README.md#run-the-mobile-fixtures)
verify proxy rejection, JavaScript and a form submission that loads a second document in the detached view.

## Proxies on mobile

Both local backends reject `proxy`, `proxyProfile` and custom site headers with
`UnsupportedBrowserOption` before creating a WebView. They leave the device's network settings
untouched. To route a page through a proxy, use the [remote browser module](../remote/README.md).
The renderer must authorize the selected profile. It keeps the proxy credentials on the server.

```kotlin
import it.skrape.browser.remote.RemoteBackend
import it.skrape.browser.skrape

suspend fun loadPage(endpoint: String, token: String, page: String): String =
    skrape(RemoteBackend(endpoint, token)) {
        request {
            url = page
            proxyProfile = "residential-de"
        }
        response { html }
    }
```

### Isolation checks

- **Android** — The API 36 emulator ran WebView 128.0.6613.88. AndroidX
  [ProxyController](https://developer.android.com/reference/androidx/webkit/ProxyController)
  applies an override to all WebViews in the app. A temporary override would affect unrelated
  renders. The instrumentation test checked rejection and ordinary navigation without setting one.
- **iOS** — iOS 17 added [per-store proxy configurations](https://developer.apple.com/documentation/webkit/wkwebsitedatastore/proxyconfigurations-cdc1).
  A Kotlin/Native 2.5.0 compile check with the iOS 26.5 SDK confirmed that the Network C APIs
  can create a CONNECT proxy, set credentials and disable failover before assigning it to
  `WKWebsiteDataStore.proxyConfigurations`. Older systems would need a runtime availability check.

In a separate iOS 18.3 simulator experiment, two concurrent nonpersistent stores used
different local proxies for a `.test` page, its redirect, script and JavaScript fetch.
Each proxy received credentials after its 407 challenge. An origin 401 received none.
Cancelling a slow load stopped its subresource request. A concurrent `URLSession` call
and a subsequent ordinary WebView reached the local server directly.

**A redirect to `127.0.0.1` bypassed the selected proxy**, including the redirected page's
script and fetch, even with `allowFailover = false`. An initial loopback URL also loaded
directly with an unreachable proxy. This prevents a per-render routing guarantee on WKWebView.
