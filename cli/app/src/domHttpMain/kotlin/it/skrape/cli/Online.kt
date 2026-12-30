package it.skrape.cli

import io.ktor.http.ContentType
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomOnlineSession
import it.skrape.browser.dom.DomWorker
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

internal fun DomWorker.online(): ((String, ActionPlan?) -> Snapshot?)? = { raw, plan ->
    destination(raw)?.let { target ->
        supervised { OnlineCapture(target).visit(this, plan) }
    }
}

internal suspend fun DomWorker.connected(url: String, client: SessionClient) {
    val target = destination(url) ?: throw InputFailure(InputError.DENIED)
    OnlineCapture(target, client).visit(this, null) ?: throw SessionEnd("DENIED")
}

private class OnlineCapture(private val initial: Destination, private val client: SessionClient? = null) {
    private val lifetime = client?.lifetime ?: HTTP_SECONDS.seconds
    private val openingDeadline = TimeSource.Monotonic.markNow() + HTTP_SECONDS.seconds
    private var requests = 0
    private var status: Int? = null
    private var reason: String? = null
    private var remainingBytes = RESPONSE_BYTES
    private var interrupted: Snapshot? = null

    suspend fun visit(worker: DomWorker, plan: ActionPlan?): Snapshot? {
        val result = try {
            withTimeout(lifetime) {
                val address = withTimeout(-openingDeadline.elapsedNow()) {
                    withContext(Dispatchers.IO) { resolveGrantedHost(initial.url) }
                } ?: return@withTimeout null
                ensureActive()
                withConnectionGrant(initial.url, address, { status = it }) { transport ->
                    run(worker, plan, transport)
                }
            }
        } catch (failure: OutputFailure) {
            throw failure
        } catch (failure: SessionEnd) {
            throw failure
        } catch (expired: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (client != null) throw SessionEnd("TIMEOUT")
            failed("TIMEOUT")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: BrowserTimeout) {
            failed("TIMEOUT")
        } catch (_: Exception) {
            // Diagnostics must never include a page URL, script, response or cookie.
            failed(reason ?: "TRANSPORT")
        } ?: return null
        if (client != null) {
            if (client.pending) throw SessionEnd(reason ?: result.error)
            return result
        }
        return record(result)
    }

    private suspend fun run(
        worker: DomWorker,
        plan: ActionPlan?,
        transport: suspend (Request) -> SkrapeResponse,
    ): Snapshot {
        val robots = withTimeout(-openingDeadline.elapsedNow()) {
            request(transport, grantedRequest(initial.origin + "/robots.txt")).robots()
        } ?: return failed("ROBOTS")
        status = null
        fun allowed(url: String): Boolean {
            val next = destination(url)
            if (next == null || next.origin != initial.origin) deny("REDIRECT")
            if (!robots.allows(next.path)) deny("ROBOTS")
            return true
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
        return DomOnlineSession(worker, initial.requestUrl, ::fetch, ::allowed, lifetime).use { page ->
            if (client != null) {
                client.serve(initial.redacted, page::snapshot, -openingDeadline.elapsedNow())
                return@use Snapshot()
            }
            perform(initial.redacted, plan, { steps ->
                try {
                    page.snapshot(steps)
                } catch (expired: BrowserTimeout) {
                    reason = "TIMEOUT"
                    throw expired
                }
            }) { interrupted = it }
        }
    }

    private suspend fun request(transport: suspend (Request) -> SkrapeResponse, input: Request): SkrapeResponse {
        if (requests >= REQUEST_LIMIT) deny("LIMIT_REACHED")
        requests++
        status = null
        val response = try {
            transport(input)
        } catch (_: it.skrape.SkrapeTimeoutException) {
            deny("TIMEOUT")
        } catch (failure: it.skrape.fetcher.FetchException) {
            deny(failure.captureReason())
        }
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
        return interrupted ?: Snapshot(error = acquisitionCode(reason))
    }

    private fun record(snapshot: Snapshot): Snapshot {
        val url = snapshot.base ?: interrupted?.base
        val final = url?.let(::destination)?.takeIf { it.origin == initial.origin }
        val html = snapshot.html?.takeIf { final != null && reason == null }
        val capture = captureMetadata(
            initial, final ?: initial, if (final != null) 200 else status, requests,
            html?.let { "UTF-8" }, html, if (html == null) reason ?: "DOM" else null,
        )
        return snapshot.copy(html = html, base = final?.redacted, capture = capture)
    }
}
