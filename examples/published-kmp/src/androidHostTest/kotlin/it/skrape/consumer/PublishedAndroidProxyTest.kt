package it.skrape.consumer

import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedAndroidProxyTest {
    @Test
    fun authenticatesPerRequestThroughThePublishedAndroidVariant() = runTest {
        suspend fun status(secret: String) = skrape {
            request {
                url = "http://origin.test/page"
                proxy {
                    host = "127.0.0.1"
                    port = 18765
                    username = "user"
                    password = secret
                }
            }
            response { responseStatus.code }
        }

        assertEquals(200, status("pass:@%"))
        assertEquals(407, status("wrong"))
    }
}
