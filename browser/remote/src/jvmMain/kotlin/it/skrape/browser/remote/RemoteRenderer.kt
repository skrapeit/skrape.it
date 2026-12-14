package it.skrape.browser.remote

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.validate
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.Semaphore
import it.skrape.fetcher.requestTimeoutMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * An HTTP renderer for authenticated, trusted clients.
 *
 * [allowRequest] controls the initial request and its actions. The selected engine controls
 * navigation, redirects and subresources after rendering starts.
 */
public class RemoteRenderer(
    private val backend: BrowserBackend,
    bearerToken: String,
    private val allowRequest: (BrowserRequest) -> Boolean,
    private val maxTimeout: Duration = 30.seconds,
    maxConcurrentRenders: Int = 2,
) : HttpHandler {
    private val authorization = "Bearer $bearerToken".encodeToByteArray()
    private val slots = Semaphore(maxConcurrentRenders)

    init {
        require(bearerToken.isNotBlank()) { "Expected a non-empty renderer token" }
        requestTimeoutMillis(maxTimeout)
        require(maxConcurrentRenders > 0) { "Expected a positive concurrency limit" }
    }

    override fun handle(exchange: HttpExchange) {
        exchange.use {
            val rejectionStatus = when {
                exchange.requestMethod != "POST" -> {
                    exchange.responseHeaders.set("Allow", "POST")
                    HttpURLConnection.HTTP_BAD_METHOD
                }
                !exchange.authorized() -> {
                    exchange.responseHeaders.set("WWW-Authenticate", "Bearer")
                    HttpURLConnection.HTTP_UNAUTHORIZED
                }
                !slots.tryAcquire() -> HttpURLConnection.HTTP_UNAVAILABLE
                else -> null
            }
            if (rejectionStatus != null) {
                exchange.reply(rejectionStatus)
            } else {
                try {
                    val payload = exchange.requestBody.readNBytes(MAX_REQUEST_BYTES + 1)
                    val (status, body) = if (payload.size > MAX_REQUEST_BYTES) {
                        Reply(HttpURLConnection.HTTP_ENTITY_TOO_LARGE)
                    } else {
                        renderPayload(payload.decodeToString())
                    }
                    exchange.reply(status, body)
                } finally {
                    slots.release()
                }
            }
        }
    }

    private fun HttpExchange.authorized(): Boolean = MessageDigest.isEqual(
        authorization,
        requestHeaders.getFirst("Authorization")?.encodeToByteArray() ?: ByteArray(0),
    )

    private fun renderPayload(payload: String): Reply {
        val request: BrowserRequest
        try {
            request = decodeRequest(payload)
            request.validate()
            require(request.timeout <= maxTimeout)
        } catch (_: IllegalArgumentException) {
            return Reply(HttpURLConnection.HTTP_BAD_REQUEST)
        }

        val policyRequest = request.copy(steps = request.steps.toList())
        return if (allowRequest(policyRequest)) render(request) else Reply(HttpURLConnection.HTTP_FORBIDDEN)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun render(request: BrowserRequest): Reply =
        try {
            backend.capabilities(request.steps).validate(request.steps)
            val result = runBlocking {
                withTimeoutOrNull(request.timeout) { backend.render(request) }
            }
            if (result == null) Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
            else Reply(HttpURLConnection.HTTP_OK, encodeSnapshot(result))
        } catch (error: UnsupportedBrowserAction) {
            Reply(HTTP_UNSUPPORTED_ACTION, error.stepIndex.toString())
        } catch (_: BrowserTimeout) {
            Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
        } catch (_: Exception) {
            Reply(HttpURLConnection.HTTP_BAD_GATEWAY)
        }
}

private data class Reply(val status: Int, val body: String? = null)

private fun HttpExchange.reply(status: Int, body: String? = null) {
    responseHeaders.set("Cache-Control", "no-store")
    if (body == null) {
        sendResponseHeaders(status, -1)
    } else {
        val bytes = body.encodeToByteArray()
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}

private const val MAX_REQUEST_BYTES = 64 * 1024
