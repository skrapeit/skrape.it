package it.skrape.cli

import io.ktor.http.ContentType
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomOnlineSession
import it.skrape.browser.dom.DomWorker
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

internal fun DomWorker.online(): ((String, ActionPlan?) -> Snapshot?)? = { raw, plan ->
    destination(raw)?.let { target ->
        supervised { OnlineCapture(target).visit(this, plan) }
    }
}

private class OnlineCapture(private val initial: Destination) {
    private var requests = 0
    private var status: Int? = null
    private var reason: String? = null
    private var remainingBytes = RESPONSE_BYTES

    suspend fun visit(worker: DomWorker, plan: ActionPlan?): Snapshot? {
        val result = try {
            withTimeout(HTTP_SECONDS.seconds) {
                val address = withContext(Dispatchers.IO) { resolveGrantedHost(initial.url) }
                    ?: return@withTimeout null
                ensureActive()
                withConnectionGrant(initial.url, address, { status = it }) { transport ->
                    run(worker, plan, transport)
                }
            }
        } catch (_: TimeoutCancellationException) {
            failed("TIMEOUT")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: BrowserTimeout) {
            failed("TIMEOUT")
        } catch (_: Exception) {
            // Diagnostics must never include a page URL, script, response or cookie.
            failed(reason ?: "TRANSPORT")
        } ?: return null
        return record(result)
    }

    private suspend fun run(
        worker: DomWorker,
        plan: ActionPlan?,
        transport: suspend (Request) -> SkrapeResponse,
    ): Snapshot {
        val robots = request(transport, grantedRequest(initial.origin + "/robots.txt")).robots()
            ?: return failed("ROBOTS")
        fun allowed(url: String): Boolean {
            val next = destination(url)
            if (next == null || next.origin != initial.origin) return false
            if (robots.allows(next.path)) return true
            reason = "ROBOTS"
            return false
        }
        suspend fun fetch(input: Request): SkrapeResponse {
            if (input.method != Method.GET || input.followRedirects || input.body != null || !allowed(input.url)) {
                deny(reason ?: "REDIRECT")
            }
            val response = request(transport, grantedRequest(input.url, input))
            if (response.status.code != 200) deny("HTTP_STATUS")
            val type = response.header("Content-Type")?.let { ContentType.parse(it) }
            if (type?.parameter("charset")?.uppercase() !in setOf(null, "UTF-8", "UTF8")) deny("CONTENT_TYPE")
            return response
        }
        return DomOnlineSession(worker, initial.requestUrl, ::fetch, ::allowed, HTTP_SECONDS.seconds).use { page ->
            perform(initial.redacted, plan, page::snapshot)
        }
    }

    private suspend fun request(transport: suspend (Request) -> SkrapeResponse, input: Request): SkrapeResponse {
        if (requests >= REQUEST_LIMIT) deny("LIMIT_REACHED")
        requests++
        status = null
        val response = transport(input)
        if (response.header("Content-Range") != null || response.status.code == 206) deny("INCOMPLETE_INPUT")
        val size = response.binaryBody?.size ?: response.body.encodeToByteArray().size
        remainingBytes -= size
        if (remainingBytes < 0 || size > DOCUMENT_BYTES) deny("LIMIT_REACHED")
        return response
    }

    private fun deny(code: String): Nothing {
        reason = code
        error("DOM request denied")
    }

    private fun failed(code: String): Snapshot {
        reason = code
        return Snapshot()
    }

    private fun record(snapshot: Snapshot): Snapshot {
        val final = snapshot.base?.let(::destination)?.takeIf { it.origin == initial.origin }
        val html = snapshot.html?.takeIf { final != null && reason == null }
        val capture = buildJsonObject {
            put("requestedUrl", initial.redacted)
            put("finalUrl", final?.redacted ?: initial.redacted)
            put("status", status?.takeIf { it in 100..599 })
            put("capturedAt", Clock.System.now().toString())
            put("encoding", html?.let { "UTF-8" })
            put("sha256", html?.digest())
            put("requests", requests)
            if (html == null) put("reason", reason ?: "DOM")
        }
        return snapshot.copy(html = html, base = final?.redacted, capture = capture)
    }
}
