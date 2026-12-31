package it.skrape.browser.remote

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.validate
import it.skrape.fetcher.ProxyConfig
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.net.HttpURLConnection
import java.security.MessageDigest
import java.util.concurrent.Semaphore
import it.skrape.fetcher.requestTimeoutMillis
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Registry built once on the renderer. Only the name is sent over the wire. */
public class ProxyProfiles internal constructor() {
    private val profiles = mutableMapOf<String, ProxyConfig>()

    public fun register(name: String, proxy: ProxyConfig) {
        remoteCapabilities.validate(BrowserRequest(proxyProfile = name))
        require(name !in profiles) { "Duplicate proxy profile" }
        profiles[name] = proxy
    }

    internal fun build(): Map<String, ProxyConfig> = profiles.toMap()
}

/**
 * An HTTP renderer for authenticated, trusted clients.
 *
 * [allowRequest] controls the initial request, proxy profile name and actions. The selected engine controls
 * navigation, redirects and subresources after rendering starts.
 */
public class RemoteRenderer(
    private val backend: BrowserBackend,
    bearerToken: String,
    private val allowRequest: (BrowserRequest) -> Boolean,
    private val maxTimeout: Duration = 30.seconds,
    maxConcurrentRenders: Int = 2,
    proxies: ProxyProfiles.() -> Unit = {},
) : HttpHandler {
    private val profiles = ProxyProfiles().apply(proxies).build()
    private val endpoint = RendererEndpoint(bearerToken, maxConcurrentRenders) { payload ->
        renderPayload(payload.decodeToString())
    }

    init {
        requestTimeoutMillis(maxTimeout)
    }

    override fun handle(exchange: HttpExchange): Unit = endpoint.handle(exchange)

    private fun renderPayload(payload: String): Reply {
        val request: BrowserRequest
        try {
            request = decodeRequest(payload)
            request.validate()
            require(request.timeout <= maxTimeout)
        } catch (error: IllegalArgumentException) {
            return when (error) {
                is UnknownRemoteAction -> unsupportedAction(error.stepIndex)
                else -> Reply(HttpURLConnection.HTTP_BAD_REQUEST)
            }
        }

        return authorize(request)
    }

    private fun authorize(request: BrowserRequest): Reply {
        val route = request.proxyProfile?.let(profiles::get)
        if (!allowRequest(request.snapshot()) || (request.proxyProfile != null && route == null)) {
            return Reply(HttpURLConnection.HTTP_FORBIDDEN)
        }
        return render(request.copy(proxyProfile = null, proxyConfig = route), request.wireVersion)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun render(request: BrowserRequest, version: Int): Reply =
        try {
            backend.capabilities(request.steps).validate(request)
            val result = runBlocking {
                withTimeoutOrNull(request.timeout) { backend.render(request) }
            }
            if (result == null) Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
            else Reply(HttpURLConnection.HTTP_OK, encodeSnapshot(result, version))
        } catch (error: UnsupportedBrowserAction) {
            unsupportedAction(error.stepIndex)
        } catch (_: UnsupportedBrowserOption) {
            Reply(HTTP_UNSUPPORTED_OPTION)
        } catch (_: BrowserTimeout) {
            Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
        } catch (_: Exception) {
            Reply(HttpURLConnection.HTTP_BAD_GATEWAY)
        }
}

internal data class Reply(val status: Int, val body: String? = null)

private fun unsupportedAction(index: Int) = Reply(HTTP_UNSUPPORTED_ACTION, index.toString())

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

/** Both protocol families authenticate before reading a payload. Only the plan endpoint accepts GET. */
internal class RendererEndpoint(
    bearerToken: String,
    maxConcurrentRenders: Int,
    private val capabilities: (() -> Reply)? = null,
    private val render: (ByteArray) -> Reply,
) {
    private val authorization = "Bearer $bearerToken".encodeToByteArray()
    private val slots = Semaphore(maxConcurrentRenders)

    init {
        require(bearerToken.isNotBlank()) { "Expected a non-empty renderer token" }
        require(maxConcurrentRenders > 0) { "Expected a positive concurrency limit" }
    }

    fun handle(exchange: HttpExchange) {
        exchange.use {
            val lookup = capabilities?.takeIf { exchange.requestMethod == "GET" }
            val rejectionStatus = when {
                exchange.requestMethod != "POST" && lookup == null -> {
                    exchange.responseHeaders.set("Allow", if (capabilities == null) "POST" else "GET, POST")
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
                    (val status, val body) = lookup?.invoke() ?: exchange.renderPayload()
                    exchange.reply(status, body)
                } finally {
                    slots.release()
                }
            }
        }
    }

    private fun HttpExchange.renderPayload(): Reply {
        val payload = requestBody.readNBytes(MAX_REQUEST_BYTES + 1)
        return if (payload.size > MAX_REQUEST_BYTES) Reply(HttpURLConnection.HTTP_ENTITY_TOO_LARGE)
        else render(payload)
    }

    private fun HttpExchange.authorized(): Boolean = MessageDigest.isEqual(
        authorization,
        requestHeaders.getFirst("Authorization")?.encodeToByteArray() ?: ByteArray(0),
    )
}
