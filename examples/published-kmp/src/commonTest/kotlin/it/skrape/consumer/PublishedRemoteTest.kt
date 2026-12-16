package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Key
import it.skrape.browser.extract
import it.skrape.core.extractor
import it.skrape.browser.remote.RemoteBackend
import it.skrape.browser.skrape
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PublishedRemoteTest {
    @Test
    fun customBackendsCanUseTheBrowserDslWithoutHttpMetadata() = runTest {
        var calls = 0
        val engine = BrowserBackend { request ->
            calls++
            BrowserSnapshot("""<h1 class="page title" lang="en" data-id>Local</h1>""", request.url)
        }
        val heading = extractor {
            "h1" {
                withClass("page", "title")
                withAttribute("data-id")
                withAttribute("lang", "en")
                text
            }
        }
        val title = skrape(engine) {
            request { url = "https://example.test/" }
            assertEquals("https://example.test/", response { url })
            extract(heading)
        }
        assertEquals("Local", title)
        assertEquals(1, calls)
    }

    @Test
    fun rendersThroughThePublishedRemoteAdapter() = runTest { render(null) }

    @Test
    fun sendsOnlyTheProxyProfileToTheRemoteRenderer() = runTest { render("residential-de") }

    private suspend fun render(profile: String?) {
        skrape(RemoteBackend("http://127.0.0.1:18765/render", "test-fixture")) {
            request {
                url = "https://example.test/form"
                if (profile != null) proxyProfile = profile
                actions {
                    fill("input", "Kotlin")
                    press(Key.Enter)
                }
            }
            assertEquals("Remote rendered", extract { titleText })
            response {
                assertEquals("https://example.test/result", url)
                val http = assertNotNull(navigation)
                assertEquals(418, http.status)
                assertEquals(listOf("first", "second"), http.cookiesFor(url).map { it.name })
            }
        }
    }
}
