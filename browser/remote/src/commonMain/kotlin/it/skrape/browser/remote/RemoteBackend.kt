package it.skrape.browser.remote

import it.skrape.SkrapeTimeoutException
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserAction
import it.skrape.browser.UnsupportedBrowserOption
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

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = remoteCapabilities

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        val response = execute(input, encodeRequest(input))
        val status = response.responseStatus.code
        if (status == HTTP_OK) return decodeResponse(response.responseBody, input.wireVersion)
        throw when (status) {
            HTTP_UNSUPPORTED_OPTION -> UnsupportedBrowserOption("Remote renderer", "the selected profile")
            HTTP_UNSUPPORTED_ACTION -> actionError(input, response.responseBody)
            HTTP_GATEWAY_TIMEOUT -> BrowserTimeout("Remote browser render timed out")
            else -> BrowserFailure("Remote renderer returned HTTP $status")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun execute(input: BrowserRequest, payload: String): SkrapeResponse {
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
                    body = payload,
                    headers = headers,
                    timeout = timeout,
                    followRedirects = false,
                ),
            )
        } catch (error: Exception) {
            throw when (error) {
                is CancellationException -> error
                is SkrapeTimeoutException -> BrowserTimeout("Remote browser request timed out", error)
                else -> BrowserFailure("Could not reach the remote browser renderer", error)
            }
        }
    }
}

private fun actionError(request: BrowserRequest, body: String): Exception {
    val index = body.toIntOrNull()
    val action = index?.let { request.steps.getOrNull(it)?.action }
    if (action == null) return BrowserFailure("Remote renderer returned an invalid step index")
    return UnsupportedBrowserAction("Remote renderer", index, action, "sequence unsupported by server engine")
}

private fun decodeResponse(body: String, version: Int): BrowserSnapshot = try {
    decodeSnapshot(body, version)
} catch (error: IllegalArgumentException) {
    throw BrowserFailure("Remote renderer returned an invalid browser snapshot", error)
}

private val RESPONSE_GRACE = 2.seconds
internal const val HTTP_UNSUPPORTED_ACTION = 422
internal const val HTTP_UNSUPPORTED_OPTION = 501
private const val HTTP_OK = 200
private const val HTTP_GATEWAY_TIMEOUT = 504
