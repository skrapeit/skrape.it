# Local browser rendering on Android and iOS

The optional `it.skrape:skrapeit-browser-webview` module uses the device's web engine. Both backends
create a WebView on the main thread, keep it outside the visible view hierarchy, and dispose
of it after rendering. The page loads directly on the device.

```kotlin
commonMain.dependencies {
    implementation("it.skrape:skrapeit-browser-webview:2.0.0")
}
```

In `androidMain`, create `it.skrape.browser.webview.AndroidWebViewBackend(context)`.
The Android artifact declares the `INTERNET` permission. On iOS, create
`it.skrape.browser.webview.WkWebViewBackend()` in `iosMain`.

```kotlin
import kotlin.time.Duration.Companion.seconds
import it.skrape.browser.BrowserBackend
import it.skrape.browser.htmlDocument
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
    response { htmlDocument { findFirst("#result").text } }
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
verify JavaScript and a form submission that loads a second document in the detached View.
