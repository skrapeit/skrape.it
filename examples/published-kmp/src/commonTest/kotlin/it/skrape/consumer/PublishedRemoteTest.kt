package it.skrape.consumer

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
    fun rendersThroughThePublishedRemoteAdapter() = runTest {
        skrape(RemoteBackend("http://127.0.0.1:18765/render", "test-fixture")) {
            request {
                url = "https://example.test/form"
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
