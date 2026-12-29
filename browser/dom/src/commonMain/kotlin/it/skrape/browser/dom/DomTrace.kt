package it.skrape.browser.dom

import it.skrape.browser.BrowserSnapshot
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse

/**
 * One opt-in render and its responses in transport order, including redirect hops.
 * Treat the trace as sensitive. URLs, response content and script errors can contain private data.
 */
public class DomTrace internal constructor(
    public val snapshot: BrowserSnapshot,
    public val responses: List<DomResponse>,
    public val scriptErrors: List<String>,
)

/** An HTTP response. Request bodies, cookies and header maps are omitted from this record. */
public class DomResponse internal constructor(
    public val url: String,
    public val method: Method,
    response: SkrapeResponse,
    public val isDocument: Boolean,
    private val bytes: ByteArray?,
) {
    public val status: Int = response.status.code
    public val contentType: String? = response.contentType
    private val text = if (bytes == null) response.body else null
    private val decoded = bytes?.let { payload -> lazy { payload.decodeToString() } }

    /** Text responses are already decoded. Only materialize a binary response's UTF-8 view on demand. */
    public val body: String get() = text ?: checkNotNull(decoded).value

    /** Original bytes for binary responses. Each read returns an independent copy. */
    public val binaryBody: ByteArray? get() = bytes?.copyOf()
}

internal class TraceRecorder : RenderCapture {
    val responses = mutableListOf<DomResponse>()
    val errors = mutableListOf<String>()
}
