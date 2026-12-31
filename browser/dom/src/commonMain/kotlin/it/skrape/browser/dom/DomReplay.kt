package it.skrape.browser.dom

import io.ktor.util.sha256
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.Credentials
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.RequestMode
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

// Record this decision rather than retaining selectors, form input or privileged script text.
internal fun BrowserRequest.passive(): Boolean =
    '#' !in url && proxyProfile == null && proxyConfig == null && headers.isEmpty() &&
        steps.all { it is BrowserStep.WaitFor }

// In particular a GET for page data must never supply an executable script or a document.
internal data class RecordedSlot(
    val index: Int,
    val destination: Destination?,
    val mode: RequestMode?,
    val credentials: Credentials?,
)

internal fun recordedSlot(index: Int, resource: ResourceRequest?): RecordedSlot =
    RecordedSlot(index, resource?.destination, resource?.mode, resource?.credentials)

/** One cursor per replay. Validate even late responses before starting the first script. */
internal class FixtureReplay private constructor(private val entries: List<Entry>) : RenderCapture {
    private var index = 0
    private var rejected = false

    private class Entry(val url: String, val slot: RecordedSlot, val response: SkrapeResponse, val responseSize: Int)

    fun reject(reason: String, hop: Int = index + 1): Nothing {
        rejected = true
        throw BrowserFailure("DOM replay hop $hop: $reason")
    }

    fun rejectResponse(reason: String): Nothing = reject(reason, index)

    fun next(request: Request, resource: ResourceRequest?, access: ResourceLoad?): SkrapeResponse {
        if (rejected || request.exclusion(access) != null) reject("unsupported request")
        val expected = entries.getOrNull(index) ?: reject("no recorded response")
        if (expected.url != request.url || expected.slot != recordedSlot(index, resource)) reject("request mismatch")
        index++
        return expected.response
    }

    fun finish() {
        if (rejected || index != entries.size) reject("unconsumed recording")
    }

    companion object {
        suspend fun open(recording: DomRecording, policy: ResourcePolicy, request: BrowserRequest): FixtureReplay {
            requireBrowser(recording.version == 1, "Unsupported DOM recording version")
            requireBrowser(
                recording.policy == policy && policy != ResourcePolicy.BROWSER_WITH_REQUESTS,
                "Incompatible DOM replay policy",
            )
            requireBrowser(
                recording.passive && request.passive(),
                "DOM replay supports public pages and CSS waits only",
            )
            requireBrowser(
                !recording.truncated && recording.entries.size in 1..MAX_SESSION_REQUESTS,
                "Empty or truncated DOM recording",
            )
            var remaining = MAX_SESSION_BYTES
            val entries = recording.entries.mapIndexed { index, hop ->
                currentCoroutineContext().ensureActive()
                val entry = hop.verify(index, remaining)
                remaining -= entry.responseSize
                entry
            }
            return FixtureReplay(entries)
        }

        private fun DomRecordedHop.verify(index: Int, remaining: Int): Entry {
            fun invalid(reason: String): Nothing = throw BrowserFailure("DOM replay hop ${index + 1}: $reason")
            if (omission != null) invalid("omitted response")
            val identity = slot ?: invalid("missing request identity")
            if (identity.index != index || method != Method.GET || isDocument != (identity.destination == null)) {
                invalid("invalid request identity")
            }
            val address = url ?: invalid("missing URL")
            if (address.sensitiveAddress() || resourceAddress(address)?.networkUrl != address) invalid("invalid URL")
            val bytes = body ?: invalid("missing body")
            if (bytes.size > minOf(WorkerWire.DOCUMENT_BYTES, remaining)) invalid("body limit exceeded")
            if (sha256(bytes).toHexString() != sha256) invalid("altered response")
            val response = restore(bytes) ?: invalid("incompatible response")
            return Entry(address, identity, response, bytes.size)
        }
    }
}

private fun DomRecordedHop.restore(bytes: ByteArray): SkrapeResponse? {
    val code = status ?: return null
    val status = SkrapeResponse.Status(code, "")
    val response = if (exactBytes) {
        SkrapeResponse.binary(bytes, status, contentType, headers, cookies = emptyList())
    } else {
        SkrapeResponse(bytes.decodeToString(), status, contentType, headers, cookies = emptyList())
    }
    return response.takeIf { unambiguous() && it.exclusion() == null && it.fixtureHeaders() == headers }
}

private fun DomRecordedHop.unambiguous(): Boolean {
    val locations = headers["location"].orEmpty()
    val types = headers["content-type"].orEmpty()
    val mediaType = types.singleOrNull()?.substringBefore(';')?.trim()
    return locations.size <= 1 && (status !in redirectCodes || !locations.singleOrNull().isNullOrBlank()) &&
        types.size <= 1 && (types.isEmpty() || mediaType.equals(contentType?.substringBefore(';')?.trim(), true))
}
