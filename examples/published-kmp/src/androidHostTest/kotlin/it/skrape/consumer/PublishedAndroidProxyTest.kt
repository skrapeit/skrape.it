package it.skrape.consumer

import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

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
            response { status.code }
        }

        expectThat(status("pass:@%")).isEqualTo(200)
        expectThat(status("wrong")).isEqualTo(407)
    }
}
