package it.skrape.consumer

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.browser.remote.RemoteBackend
import it.skrape.browser.skrape
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class PublishedRemoteTest {
    @Test
    fun customBackendsCanUseTheBrowserDslWithoutHttpMetadata() = runTest {
        val engine = BrowserBackend { request -> BrowserSnapshot("<h1>Local</h1>", request.url) }
        val title = skrape(engine) {
            request { url = "https://example.test/" }
            response { htmlDocument { findFirst("h1").text } }
        }
        assertEquals("Local", title)
    }

    @Test
    fun rendersThroughThePublishedRemoteAdapter() = runTest { render(null) }

    @Test
    fun sendsOnlyTheProxyProfileToTheRemoteRenderer() = runTest { render("residential-de") }

    private suspend fun render(profile: String?) {
        skrape(RemoteBackend("http://127.0.0.1:18765/render", "test-fixture")) {
            request {
                url = "https://example.test/form"
                if (profile != null) proxyProfile(profile)
                actions {
                    fill("input", "Kotlin")
                    press(Key.Enter)
                }
            }
            response {
                assertEquals("Remote rendered", htmlDocument { titleText })
                assertEquals("https://example.test/result", url)
                val http = assertNotNull(navigation)
                assertEquals(418, http.status)
                assertEquals(listOf("first", "second"), http.cookiesFor(url).map { it.name })
            }
        }
    }
}
