package it.skrape.skrapeitexample

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.InetAddress
import java.util.Base64
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Test
import org.junit.runner.RunWith
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isNull

@RunWith(AndroidJUnit4::class)
class PublishedLibraryTest {
    @Test
    fun parsesHtmlFromPublishedArtifact() {
        expectThat(LibrarySmokeProbe.parse(HTML)).isEqualTo("Local fixture")
    }

    @Test
    fun fetchesAndParsesHttpResponse() {
        fixture().use { server ->
            expectThat(LibrarySmokeProbe.fetch("http://127.0.0.1:${server.port}/")).isEqualTo("Local fixture")
        }
    }

    @Test
    fun proxyCredentialsStayOnTheSelectedRoute() {
        fixture().use { origin ->
            fixture().use { proxy ->
                val url = "http://127.0.0.1:${origin.port}/page"
                val user = "user_country_de_session_123"
                val password = "pass:@%"
                val token = Base64.getEncoder().encodeToString("$user:$password".toByteArray())
                expectThat(LibrarySmokeProbe.fetch(url, proxy.port, user, password)).isEqualTo("Local fixture")
                expectThat(origin.requestCount).isEqualTo(0)
                expectThat(proxy.requestCount).isEqualTo(1)
                val forwarded = proxy.takeRequest()
                expectThat(forwarded.target).isEqualTo(url)
                expectThat(forwarded.headers["Proxy-Authorization"]).isEqualTo("Basic $token")
                expectThat(forwarded.headers["Authorization"]).isNull()

                expectThat(LibrarySmokeProbe.fetch(url)).isEqualTo("Local fixture")
                expectThat(proxy.requestCount).isEqualTo(1)
                expectThat(origin.requestCount).isEqualTo(1)
                expectThat(origin.takeRequest().headers["Proxy-Authorization"]).isNull()
            }
        }
    }

    @Test
    fun loadsProfilesFromTheBundledHtml() {
        val resources = InstrumentationRegistry.getInstrumentation().targetContext.resources
        expectThat(LibrarySmokeProbe.sampleProfiles(resources))
            .isEqualTo(listOf("Alex Rivera — Documentation", "Sam Lee — Testing"))
    }

    private fun fixture() = MockWebServer().apply {
        enqueue(MockResponse.Builder().body(HTML).build())
        // The emulator can start before its resolver knows the localhost name.
        start(InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)), 0)
    }

    private companion object {
        const val HTML = "<html><head><title>Local fixture</title></head><body>Example</body></html>"
    }
}
