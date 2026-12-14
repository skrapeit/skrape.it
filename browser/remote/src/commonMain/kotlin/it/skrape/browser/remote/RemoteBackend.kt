package it.skrape.browser.remote

import io.ktor.client.plugins.HttpRequestTimeoutException
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.action
import it.skrape.browser.validate
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Sends browser requests to a skrape.it renderer over HTTP. */
public class RemoteBackend(
    private val endpoint: String,
    private val bearerToken: String? = null,
) : BrowserBackend {
    init {
        BrowserRequest(endpoint).validate()
        require(bearerToken == null || bearerToken.isNotBlank()) { "Expected a non-empty bearer token" }
    }

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities("Remote renderer")

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.copy(steps = request.steps.toList())
        input.validate()
        val response = execute(input)
        return when (val status = response.responseStatus.code) {
            HTTP_OK -> decodeResponse(response.responseBody)
            HTTP_UNSUPPORTED_ACTION -> rejectAction(input, response.responseBody)
            HTTP_GATEWAY_TIMEOUT -> throw BrowserTimeout("Remote browser render timed out")
            else -> throw BrowserFailure("Remote renderer returned HTTP $status")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun execute(input: BrowserRequest): SkrapeResponse {
        val timeout = minOf(input.timeout + RESPONSE_GRACE, Int.MAX_VALUE.milliseconds)
        val headers = buildMap {
            put("Content-Type", "application/json")
            bearerToken?.let { put("Authorization", "Bearer $it") }
        }
        return try {
            HttpFetcher.fetch(
                Request(
                    url = endpoint,
                    method = Method.POST,
                    body = encodeRequest(input),
                    headers = headers,
                    timeout = timeout,
                    followRedirects = false,
                ),
            )
        } catch (error: Exception) {
            throw when (error) {
                is CancellationException -> error
                is HttpRequestTimeoutException -> BrowserTimeout("Remote browser request timed out", error)
                else -> BrowserFailure("Could not reach the remote browser renderer", error)
            }
        }
    }
}

private fun rejectAction(request: BrowserRequest, body: String): Nothing {
    val index = body.toIntOrNull()
    val action = index?.let { request.steps.getOrNull(it)?.action }
    if (action == null) throw BrowserFailure("Remote renderer returned an invalid step index")
    throw UnsupportedBrowserAction("Remote renderer", index, action, "sequence unsupported by server engine")
}

private fun decodeResponse(body: String): BrowserSnapshot = try {
    decodeSnapshot(body)
} catch (error: IllegalArgumentException) {
    throw BrowserFailure("Remote renderer returned an invalid browser snapshot", error)
}

private val RESPONSE_GRACE = 2.seconds
internal const val HTTP_UNSUPPORTED_ACTION = 422
private const val HTTP_OK = 200
private const val HTTP_GATEWAY_TIMEOUT = 504
