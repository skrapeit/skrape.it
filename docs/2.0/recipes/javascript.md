# Scrape a JavaScript page with skrape{it} Browser

Use this pattern when a click changes part of a page. Wait for the new state before extracting it.

**Example.** A cinema shows today’s screenings at 14:00 and 17:15. Click **Tomorrow** and two new times appear.
One is sold out. Your app should return just `[18:30]`.

## Run the cinema example offline

[Download the cinema project](https://skrape.it/cinema.zip) on a
[supported Linux or macOS host](../../../browser/dom/README.md#supported-hosts).
Unzip it, open the folder and run `gradle run` with Gradle 9.9.4 and JDK 17.
You should see `[18:30]`. The project includes the sample page and its script.
Once Gradle has the dependencies, try `gradle --offline run`.

Using your own project? [Configure Maven Central](../install.md#gradle), add
`implementation("it.skrape:skrapeit-browser-dom:2.0.0-rc.3")` and use this `Main.kt`.
The browser and parser come with that one dependency.

```kotlin
import it.skrape.browser.dom.DomPageSession
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.time

val available = extractor { "#shows li:not(.sold-out)" { time { eachText } } }

suspend fun main() {
    val html = """
        <button id="tomorrow">Tomorrow</button>
        <ul id="shows">
          <li><time>14:00</time></li>
          <li><time>17:15</time></li>
        </ul>
        <script>
          document.querySelector('#tomorrow').onclick = () => {
            const shows = document.querySelector('#shows')
            shows.innerHTML = '<li><time>18:30</time></li><li class="sold-out"><time>21:00</time></li>'
            shows.setAttribute('data-day', 'tomorrow')
          }
        </script>
    """.trimIndent()

    check(htmlDocument(html).extract(available) == listOf("14:00", "17:15"))
    val tomorrow = DomPageSession(html).use { page ->
        page.snapshot {
            click("#tomorrow")
            waitFor("#shows[data-day=tomorrow]")
        }
    }
    val times = htmlDocument(tomorrow.html).extract(available)
    check(times == listOf("18:30"))
    println(times)
}
```

`time` already exists before the click. Waiting for it could give you today's programme.
Wait for evidence of the change, such as a date on the new list. The selector skips the
sold-out row, and `use` closes the browser session.

## Switch to a live listing

For a page with the same structure, put this in `Listing.kt` next to the first file.
Call `tomorrow(url)` from the suspending `main` with your listing URL. Adjust the selectors
to match your cinema. The function reuses `available` from the offline example.

```kotlin
import it.skrape.browser.dom.domBrowser
import it.skrape.browser.extract
import it.skrape.browser.skrape

private val browser = domBrowser()

suspend fun tomorrow(urlToVisit: String) = skrape(browser) {
    request {
        url = urlToVisit
        actions {
            click("#tomorrow")
            waitFor("#shows[data-day=tomorrow]")
        }
    }
    extract(available)
}
```

`domBrowser()` creates **skrape{it} Browser**. If the cinema uses an interactive seat map
that needs Chromium, [switch to Playwright or direct CDP](../browser.md#when-to-use-chromium).
For mobile apps, [share the actions between Android and iOS](mobile.md) or
[run the browser on your server](../../../browser/remote/README.md).
