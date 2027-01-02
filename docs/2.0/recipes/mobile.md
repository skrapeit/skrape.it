# Share a web scraper between Android and iOS

Share the extraction rule in common Kotlin code and let each device supply its own web engine.

**Example.** The Android and iPhone versions of a cinema app must agree about tomorrow’s available
shows. The devices already have browsers. Kotlin Multiplatform lets them share the
clicks, the wait and the extraction rules.

## Write the rule once

Use [Maven Central](../install.md) and add
`implementation("it.skrape:skrapeit-browser-webview:2.0.0-rc.3")` in
`commonMain.dependencies`. Put this in `commonMain`, the directory compiled for both apps.

```kotlin
import it.skrape.browser.BrowserBackend
import it.skrape.browser.extract
import it.skrape.browser.skrape
import it.skrape.core.extractor
import it.skrape.selects.html5.time

val available = extractor { "#shows li:not(.sold-out)" { time { eachText } } }

suspend fun tomorrow(browser: BrowserBackend, listing: String) = skrape(browser) {
    request {
        url = listing
        actions {
            click("#tomorrow")
            waitFor("#shows[data-day=tomorrow]")
        }
    }
    extract(available)
}
```

## Choose the browser on each phone

Call the shared function from a coroutine in your app. Pass the same HTTPS listing
to both versions. These adapters assume the cinema layout in the [JavaScript recipe](javascript.md).

In `androidMain`, provide an Android context.

```kotlin
import android.content.Context
import it.skrape.browser.webview.AndroidWebViewBackend

suspend fun androidTimes(context: Context, listing: String) =
    tomorrow(AndroidWebViewBackend(context), listing)
```

In `iosMain`, use WebKit.

```kotlin
import it.skrape.browser.webview.WkWebViewBackend

suspend fun iosTimes(listing: String) = tomorrow(WkWebViewBackend(), listing)
```

## Check both apps with one test

Add `implementation(kotlin("test"))` in `commonTest.dependencies`. Put this test in
`commonTest` in the same package as `available`. It checks the mapping on the result of the click.

```kotlin
import it.skrape.core.extract
import it.skrape.core.htmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals

class CinemaTest {
    @Test
    fun onlyOffersSeatsThatAreStillAvailable() {
        val page = htmlDocument("""
            <ul id="shows" data-day="tomorrow">
              <li><time>18:30</time></li>
              <li class="sold-out"><time>21:00</time></li>
            </ul>
        """)
        assertEquals(listOf("18:30"), page.extract(available))
    }
}
```

Run the [device fixtures](../../../browser/webview/README.md) to check actual navigation on each
platform. To avoid a visit from every phone, [serve one scheduled result](feedapi.md) from your backend.
