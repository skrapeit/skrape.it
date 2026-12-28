package it.skrape.cli

import io.ktor.http.*
import it.skrape.fetcher.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

internal actual val networkEnabled = true

internal actual fun jobTarget(raw: String): String? {
    if ('?' in raw || '#' in raw) return null
    val target = destination(raw) ?: return null
    if (!permittedStart(target.url)) return null
    return target.requestUrl
}

internal actual fun acquire(raw: String): Capture? =
    requestPage(raw, HTTP_SECONDS.seconds.inWholeMilliseconds, redirects = true)

internal actual fun listingPage(raw: String, millis: Long, bytes: Int): Capture? =
    requestPage(raw, millis, redirects = false, documentBytes = bytes)

private fun requestPage(raw: String, millis: Long, redirects: Boolean, documentBytes: Int = DOCUMENT_BYTES): Capture? = runBlocking {
    val initial = destination(raw) ?: return@runBlocking null
    val capture = Acquisition(initial, documentBytes)
    try {
        withTimeout(millis) {
            val address = withContext(Dispatchers.IO) { resolveGrantedHost(initial.url) } ?: return@withTimeout null
            ensureActive()
            withConnectionGrant(initial.url, address, capture::received) { fetcher -> capture.fetch(fetcher, redirects) }
        }
    } catch (_: TimeoutCancellationException) {
        capture.failed("TIMEOUT")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: it.skrape.SkrapeTimeoutException) {
        capture.failed("TIMEOUT")
    } catch (error: FetchException) {
        // The current Native preview exposes its byte-limit failure as an IOException.
        // Pin this mapping to the staged fetcher with the chunk and oversize fixtures.
        capture.failed(error.captureReason())
    } catch (_: Exception) {
        // Engine diagnostics can contain the raw URL, proxy, response headers or DNS data.
        capture.failed("TRANSPORT")
    }
}

internal fun FetchException.captureReason(): String =
    if (cause?.message == "Response exceeded $RESPONSE_BYTES bytes") "LIMIT_REACHED" else "TRANSPORT"

internal fun SkrapeResponse.robots(): Robots? = when (status.code) {
    404, 410 -> Robots("")
    200 -> Robots(body)
    else -> null
}

internal fun grantedRequest(url: String, template: Request? = null) = Request(
    url = url, followRedirects = false, userAgent = "SkrapeIt/0.2",
    headers = mapOf("Connection" to "close", "Accept-Encoding" to "identity") + template?.headers.orEmpty(),
    timeout = minOf(8.seconds, template?.timeout ?: 8.seconds),
)

private class Acquisition(private val initial: Destination, private val documentBytes: Int) {
    private var current = initial
    private var status: Int? = null
    private var charset: String? = null
    private var requests = 0

    fun received(value: Int) {
        status = value.takeIf { it in 100..599 }
    }

    suspend fun fetch(transport: suspend (Request) -> SkrapeResponse, redirects: Boolean): Capture {
        val rules = request(transport, initial.origin + "/robots.txt")
        val robots = rules.robots() ?: return failed("ROBOTS")
        status = null
        var target = initial
        while (true) {
            if (!robots.allows(target.path)) return failed("ROBOTS")
            current = target
            status = null
            val response = request(transport, current.requestUrl)
            when (response.status.code) {
                301, 302, 303, 307, 308 -> {
                    if (!redirects) return failed("REDIRECT")
                    val location = response.headerValues("Location").singleOrNull() ?: return failed("REDIRECT")
                    if (requests == REQUEST_LIMIT) return failed("LIMIT_REACHED")
                    target = current.redirect(location) ?: return failed("REDIRECT")
                }
                200 -> return document(response)
                206 -> return failed("INCOMPLETE_INPUT")
                else -> return failed("HTTP_STATUS")
            }
        }
    }

    private suspend fun request(transport: suspend (Request) -> SkrapeResponse, url: String): SkrapeResponse {
        requests++
        return transport(grantedRequest(url))
    }

    private fun document(response: SkrapeResponse): Capture {
        if (response.header("Content-Range") != null) return failed("INCOMPLETE_INPUT")
        val type = response.header("Content-Type")?.let { ContentType.parse(it) }
        if (type != null && !type.match(ContentType.Text.Html) && !type.match(ContentType.Text.Plain) &&
            !type.match("application/xhtml+xml")) return failed("CONTENT_TYPE")
        charset = when (type?.parameter("charset")?.uppercase()) {
            null, "UTF-8", "UTF8" -> "UTF-8"
            "ISO-8859-1", "ISO_8859_1", "LATIN1" -> "ISO-8859-1"
            else -> return failed("CONTENT_TYPE")
        }
        val body = response.body
        if (body.length > documentBytes || body.encodeToByteArray().size > documentBytes) return failed("LIMIT_REACHED")
        return Capture.Page(body, current.redacted, metadata(html = body))
    }

    fun failed(reason: String): Capture.Failure {
        return Capture.Failure(acquisitionCode(reason), metadata(reason = reason))
    }

    private fun metadata(html: String? = null, reason: String? = null): JsonObject =
        captureMetadata(initial, current, status, requests, charset, html, reason)
}

internal fun acquisitionCode(reason: String?): String = when (reason) {
    "LIMIT_REACHED", "INCOMPLETE_INPUT" -> reason
    else -> "ACQUISITION_FAILED"
}

internal fun captureMetadata(
    initial: Destination,
    current: Destination,
    status: Int?,
    requests: Int,
    encoding: String?,
    html: String?,
    reason: String?,
): JsonObject = buildJsonObject {
    put("requestedUrl", initial.redacted)
    put("finalUrl", current.redacted)
    put("status", status?.takeIf { it in 100..599 })
    put("capturedAt", Clock.System.now().toString())
    put("encoding", encoding)
    put("sha256", html?.digest())
    put("requests", requests)
    reason?.let { put("reason", it) }
}
