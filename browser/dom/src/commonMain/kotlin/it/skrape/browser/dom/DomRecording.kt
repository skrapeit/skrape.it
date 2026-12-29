package it.skrape.browser.dom

import io.ktor.http.HttpStatusCode
import io.ktor.util.sha256
import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Clock

/**
 * In-memory manifest for a single [DomBackend.record] call. [source] is the caller's fixture ID,
 * [capturedAt] is the UTC start instant and [entries] follows transport order. A denied resource
 * occupies a slot without a response. Ordinary snapshots, script errors and cookies are never included.
 *
 * [truncated] indicates a recording limit. [complete] means every observed hop was retained.
 * It does not imply that running the captured code is safe.
 */
public class DomRecording @Suppress("LongParameterList") internal constructor(
    public val source: String,
    public val capturedAt: String,
    public val policy: ResourcePolicy,
    public val entries: List<DomRecordedHop>,
    public val truncated: Boolean,
    internal val passive: Boolean,
    internal val followRedirects: Boolean,
    /** Schema version for DOM recordings, independent of the CLI saved-run format. */
    public val version: Int = 1,
) {
    public val complete: Boolean = !truncated && entries.all { it.omission == null }
}

/** Why a manifest entry has no retained URL, headers or body. */
public enum class DomOmission {
    DENIED,
    SENSITIVE,
    UNSUPPORTED_REQUEST,
    UNSUPPORTED_ENCODING,
    INCOMPLETE_RESPONSE,
    LIMIT,
    NOT_APPROVED,
}

/**
 * One request in [DomRecording.entries]. [method] and [status] are absent for an undispatched
 * resource. A non-null [omission] leaves only these fields and the [isDocument] flag.
 *
 * The approval callback sees a candidate with its network [url], [contentType] and selected
 * response [headers] under lowercase names. Repeated values keep their original order.
 * [sha256] is the lowercase hexadecimal SHA-256 of [body]. Treat even candidates as sensitive.
 */
public class DomRecordedHop internal constructor(
    public val method: Method?,
    public val isDocument: Boolean,
    public val status: Int?,
    public val omission: DomOmission?,
    private val content: RecordedContent? = null,
    internal val slot: RecordedSlot? = null,
) {
    public val url: String? get() = content?.url
    public val contentType: String? get() = content?.contentType
    public val headers: Map<String, List<String>> get() = content?.headers.orEmpty()
    public val sha256: String? get() = content?.sha256

    /** A fresh copy of the binary payload or the supplied text encoded as UTF-8. */
    public val body: ByteArray? get() = content?.bytes?.copyOf()

    /** True only when the transport supplied binary bytes, never for re-encoded text. */
    public val exactBytes: Boolean get() = content?.exactBytes == true
}

internal class RecordedContent(
    val url: String,
    val contentType: String?,
    val headers: Map<String, List<String>>,
    val bytes: ByteArray,
    val exactBytes: Boolean,
) {
    val sha256: String = sha256(bytes).toHexString()
}

internal class FixtureRecorder(
    private val source: String,
    maxBytes: Int,
    private val approve: (DomRecordedHop) -> Boolean,
) : RenderCapture {
    private val started = Clock.System.now().toString()
    private val entries = mutableListOf<DomRecordedHop>()
    private var remaining = maxBytes
    private var truncated = false

    init {
        require(source.matches(Regex("[A-Za-z][A-Za-z0-9._-]{0,63}"))) { "Invalid recording source ID" }
        require(maxBytes in 0..MAX_SESSION_BYTES) { "Invalid recording byte budget" }
    }

    fun finish(policy: ResourcePolicy, passive: Boolean, followRedirects: Boolean): DomRecording =
        DomRecording(source, started, policy, buildList { addAll(entries) }, truncated, passive, followRedirects)

    fun omit(reason: DomOmission, method: Method? = null, status: Int? = null) {
        if (entries.size < MAX_SESSION_REQUESTS) {
            entries += DomRecordedHop(method, false, status, reason)
        } else {
            truncated = true
        }
    }

    // Reserve the slot and inspect the mutable request before handing it to the transport.
    fun begin(request: Request, resource: ResourceRequest?, access: ResourceLoad?): Pending? {
        if (entries.size == MAX_SESSION_REQUESTS) {
            truncated = true
            return null
        }
        val slot = entries.size
        entries += DomRecordedHop(request.method, resource == null, null, DomOmission.INCOMPLETE_RESPONSE)
        return Pending(slot, request, access, resource)
    }

    inner class Pending(
        private val slot: Int,
        request: Request,
        access: ResourceLoad?,
        resource: ResourceRequest?,
    ) {
        private val identity = recordedSlot(slot, resource)
        private val url = request.url
        private val excluded = request.exclusion(access)

        fun deny(status: Int) = skip(status, DomOmission.DENIED)

        private fun skip(status: Int, reason: DomOmission) {
            if (reason == DomOmission.LIMIT) truncated = true
            val hop = entries[slot]
            entries[slot] = DomRecordedHop(hop.method, hop.isDocument, status, reason)
        }

        suspend fun capture(response: SkrapeResponse, binary: ByteArray?, finalAccess: ResourceLoad? = null) {
            currentCoroutineContext().ensureActive()
            val status = response.status.code
            val reason = when {
                finalAccess?.usable(response) == false -> DomOmission.DENIED
                excluded != null -> excluded
                else -> response.exclusion()
            }
            if (reason != null) return skip(status, reason)
            val headers = response.fixtureHeaders() ?: return skip(status, DomOmission.LIMIT)
            val bytes = binary ?: response.body.encodeToByteArray()
            when {
                response.missingFetchHeaders(finalAccess, headers) -> skip(status, DomOmission.INCOMPLETE_RESPONSE)
                bytes.size > remaining -> skip(status, DomOmission.LIMIT)
                binary == null && !response.supportsText(headers, bytes) ->
                    skip(status, DomOmission.UNSUPPORTED_ENCODING)
                else -> retain(status, RecordedContent(url, response.contentType, headers, bytes, binary != null))
            }
        }

        private fun retain(status: Int, content: RecordedContent) {
            val hop = entries[slot]
            val entry = DomRecordedHop(hop.method, hop.isDocument, status, null, content, identity)
            if (approve(entry)) {
                remaining -= content.bytes.size
                entries[slot] = entry
            } else {
                skip(status, DomOmission.NOT_APPROVED)
            }
        }
    }
}

private val defaultUserAgent = Request().userAgent

internal fun Request.exclusion(access: ResourceLoad?): DomOmission? = when {
    access?.opaque == true -> DomOmission.DENIED
    // The worker verifies integrity only after the transport has returned.
    !access?.request?.integrity.isNullOrEmpty() -> DomOmission.UNSUPPORTED_REQUEST
    method != Method.GET || body != null -> DomOmission.UNSUPPORTED_REQUEST
    authentication != null || cookies.isNotEmpty() || proxyConfig != null ||
        headers.isNotEmpty() || userAgent != defaultUserAgent || url.sensitiveAddress() -> DomOmission.SENSITIVE
    else -> null
}

// Browser-mode fetch can expose custom fields to scripts. Never silently lose one or copy it by default.
private fun SkrapeResponse.missingFetchHeaders(
    access: ResourceLoad?,
    selected: Map<String, List<String>>,
): Boolean = access?.request?.destination == Destination.FETCH && headers.keys.any { it.lowercase() !in selected }

private val httpStatus = 200..599

internal fun SkrapeResponse.exclusion(): DomOmission? = when {
    hasSensitiveMetadata() -> DomOmission.SENSITIVE
    status.code !in httpStatus || status.code == HttpStatusCode.PartialContent.value ||
        header("Content-Range") != null -> DomOmission.INCOMPLETE_RESPONSE
    anyHeader("Content-Encoding") { !it.trim().equals("identity", true) } -> DomOmission.UNSUPPORTED_ENCODING
    else -> null
}

private fun SkrapeResponse.hasSensitiveMetadata(): Boolean =
    cookies.isNotEmpty() || header("Set-Cookie") != null || anyHeader("Location") { it.sensitiveAddress() } ||
        contentType?.any(Char::isISOControl) == true ||
        headers.values.any { values -> values.any { value -> value.any { it == '\r' || it == '\n' } } }

private fun SkrapeResponse.anyHeader(name: String, test: (String) -> Boolean): Boolean =
    headers.any { [key, values] -> key.equals(name, true) && values.any(test) }

private fun SkrapeResponse.supportsText(headers: Map<String, List<String>>, bytes: ByteArray): Boolean {
    val types = headers["content-type"].orEmpty() + listOfNotNull(contentType)
    return types.all { type ->
        type.split(';').drop(1).all { parameter ->
            !parameter.substringBefore('=').trim().equals("charset", true) ||
                parameter.substringAfter('=').trim().removeSurrounding("\"").equals("UTF-8", true)
        }
    } && body == bytes.decodeToString()
}

internal fun String.sensitiveAddress(): Boolean = any { it in "?#;@" || it.isISOControl() }

private val fixtureFields = setOf(
    "location", "content-type", "content-language", "cache-control", "x-content-type-options",
    "content-security-policy", "cross-origin-resource-policy", "access-control-allow-origin",
    "access-control-allow-credentials", "access-control-expose-headers",
)
private const val MAX_HEADER_CHARS = 16 * 1024
private const val MAX_HEADER_VALUES = 64

@Suppress("ReturnCount") // Stop at the first limit, without producing a partial header list.
internal fun SkrapeResponse.fixtureHeaders(): Map<String, List<String>>? {
    var remaining = MAX_HEADER_CHARS - contentType.orEmpty().length
    if (remaining < 0) return null
    var count = 0
    val selected = mutableMapOf<String, MutableList<String>>()
    for ([name, values] in headers) {
        if (name.length > MAX_HEADER_CHARS) return null
        val key = name.lowercase()
        if (key !in fixtureFields) continue
        for (value in values) {
            remaining -= key.length + value.length
            if (remaining < 0 || ++count > MAX_HEADER_VALUES) return null
            selected.getOrPut(key) { mutableListOf() }.add(value)
        }
    }
    return buildMap {
        for ([key, values] in selected) put(key, buildList { addAll(values) })
    }
}
