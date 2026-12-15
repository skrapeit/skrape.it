package it.skrape.browser.remote

import it.skrape.browser.BrowserRequest
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds

class RemoteProtocolTest {
    @Test
    fun keepsTheVersionOneMillisecondWireFormat() {
        val request = BrowserRequest("https://example.test/", timeout = 1_234.milliseconds)
        val encoded = encodeRequest(request)
        assertContains(encoded, "\"timeoutMillis\":1234")
        assertEquals(request, decodeRequest(encoded))
        val largest = request.copy(timeout = Int.MAX_VALUE.milliseconds)
        assertEquals(largest, decodeRequest(encodeRequest(largest)))
    }
}
