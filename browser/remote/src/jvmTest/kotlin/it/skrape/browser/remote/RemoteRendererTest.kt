package it.skrape.browser.remote

import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.fetcher.Cookie
import it.skrape.fetcher.Domain
import it.skrape.fetcher.Expires
import it.skrape.fetcher.SameSite
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RemoteRendererTest {
    @Test
    fun rendersTheSameActionsAndMetadataOnTheServer() {
        val request = BrowserRequest(TARGET).apply {
            actions {
                waitFor("#ready")
                fill("input", "Kotlin")
                click("button")
                press(Key.Enter)
                javascript("document.title = 'remote'")
            }
        }
        val page = BrowserSnapshot(
            "<title>remote</title>",
            "$TARGET/result",
            Navigation(
                status = 418,
                statusText = "Teapot",
                headers = listOf("X-Trace" to "first", "X-Trace" to "second"),
                cookies = listOf(
                    Cookie(
                        name = "session",
                        value = "abc",
                        expires = Expires.Date("Wed, 21 Oct 2037 07:28:00 GMT"),
                        maxAge = 80,
                        domain = Domain("example.test", true),
                        path = "/form",
                        sameSite = SameSite.STRICT,
                        secure = true,
                        httpOnly = true,
                    ),
                ),
                responseUrl = "$TARGET/result",
            ),
        )
        withRenderer({ received ->
            assertEquals(request, received)
            page
        }) { endpoint ->
            assertEquals(page, runBlocking { RemoteBackend(endpoint, TOKEN).render(request) })
        }
    }

    @Test
    fun rejectsUnauthorizedAndForbiddenRequests() = withRenderer({ error("This backend must not run") }) { endpoint ->
        val request = BrowserRequest(TARGET)
        val unauthorized = assertThrows<BrowserFailure> {
            runBlocking { RemoteBackend(endpoint).render(request) }
        }
        assertTrue(unauthorized.message.orEmpty().contains("401"))

        val forbidden = assertThrows<BrowserFailure> {
            runBlocking { RemoteBackend(endpoint, TOKEN).render(request.copy(url = "https://other.example")) }
        }
        assertTrue(forbidden.message.orEmpty().contains("403"))
    }

    @Test
    fun rendersTheValidatedRequestEvenIfThePolicyModifiesItsCopy() {
        val request = BrowserRequest(TARGET).apply { actions { click("button") } }
        withRenderer(
            backend = { received ->
                assertEquals(request, received)
                BrowserSnapshot("ok", received.url)
            },
            allowRequest = {
                it.url = "https://other.example"
                it.steps = emptyList()
                true
            },
        ) { endpoint ->
            val page = runBlocking { RemoteBackend(endpoint, TOKEN).render(request) }
            assertEquals(TARGET, page.url)
        }
    }

    @Test
    fun acceptsTheTimeoutLimitAndRejectsLongerTimeouts() =
        withRenderer({ BrowserSnapshot("ok", it.url) }) { endpoint ->
            val client = RemoteBackend(endpoint, TOKEN)
            val request = BrowserRequest(TARGET, timeoutMillis = 30_000)
            assertEquals("ok", runBlocking { client.render(request) }.html)
            val failure = assertThrows<BrowserFailure> {
                runBlocking { client.render(request.copy(timeoutMillis = 30_001)) }
            }
            assertTrue(failure.message.orEmpty().contains("400"))
        }

    @Test
    fun rendererEnforcesTheDeadlineForCooperativeBackends() = withRenderer({
        delay(10_000)
        error("The renderer must cancel this backend")
    }) { endpoint ->
        assertThrows<BrowserTimeout> {
            runBlocking { RemoteBackend(endpoint, TOKEN).render(BrowserRequest(TARGET, timeoutMillis = 100)) }
        }
    }

    @Test
    fun rejectsMalformedRequestsAndUnsupportedProtocolVersions() =
        withRenderer({ error("This backend must not run") }) { endpoint ->
            val client = HttpClient.newHttpClient()
            val request = HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $TOKEN")
            for (body in listOf("{}", "{", """{"version":2,"url":"$TARGET","timeoutMillis":5000,"steps":[]}""")) {
                val response = client.send(
                    request.POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                    HttpResponse.BodyHandlers.discarding(),
                )
                assertEquals(400, response.statusCode())
            }
        }

    private fun withRenderer(
        backend: BrowserBackend,
        allowRequest: (BrowserRequest) -> Boolean = { it.url == TARGET },
        block: (String) -> Unit,
    ) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/render", RemoteRenderer(backend, TOKEN, allowRequest))
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/render")
        } finally {
            server.stop(0)
        }
    }
}

private const val TARGET = "https://example.test"
private const val TOKEN = "remote-fixture"
