package it.skrape.browser.dom

import io.ktor.http.Url
import it.skrape.SkrapeTimeoutException
import it.skrape.browser.*
import it.skrape.browser.protocol.WorkerWire
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import it.skrape.fetcher.request.buildHeaders
import it.skrape.fetcher.requestTimeoutMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * One cookie jar and one deadline per render. Supply a [renderer] for the target platform and a
 * single-hop [fetch] that respects the request proxy, timeout and followRedirects=false.
 * The JVM factory supplies both. [allowUrl] is invoked for every network destination including redirects.
 * Script requests and form submissions are restricted to the document origin by default.
 * Use trusted start URLs and restrict network access in the supplied transport for untrusted sites.
 */
public class DomBackend @Suppress("LongParameterList") private constructor(
    private val policy: ResourcePolicy,
    internal val renderer: ScriptRenderer,
    private val fetch: suspend (Request) -> SkrapeResponse,
    private val allowUrl: (String) -> Boolean,
    private val allowExternalResource: (String) -> Boolean,
    private val proxy: ProxyCapabilities,
    private val configureNavigation: Request.() -> Unit,
    private val skippedResources: ResourceSkips,
) : BrowserBackend {
    public constructor(
        renderer: ScriptRenderer,
        fetch: suspend (Request) -> SkrapeResponse,
        allowUrl: (String) -> Boolean = { true },
        allowExternalResource: (String) -> Boolean = { false },
        proxy: ProxyCapabilities = ProxyCapabilities(),
        configureNavigation: Request.() -> Unit = {},
    ) : this(
        ResourcePolicy.SAME_ORIGIN, renderer, fetch, allowUrl, allowExternalResource, proxy, configureNavigation,
        ResourceSkips.NONE,
    )

    /** Return a new backend. In browser mode the legacy external read grant has no effect. */
    public fun withResourcePolicy(policy: ResourcePolicy): DomBackend = DomBackend(
        policy, renderer, fetch, allowUrl, allowExternalResource, proxy, configureNavigation, skippedResources,
    )

    /**
     * Return a new backend that skips GETs for external scripts, modules and stylesheets
     * at the exact outgoing [urls], including query strings. The rules apply after policy
     * checks on each hop, including redirects. Documents and Fetch/XHR are unaffected.
     * Missing resources can change the result. Skipped requests make a recording incomplete.
     * Pass an empty set to restore normal loading.
     *
     * @throws IllegalArgumentException for more than 32 URLs or an entry that exceeds 2 KiB
     * in UTF-8 or is not an absolute HTTP(S) URL without user information or a fragment.
     */
    public fun withSkippedResources(urls: Set<String>): DomBackend = DomBackend(
        policy, renderer, fetch, allowUrl, allowExternalResource, proxy, configureNavigation, ResourceSkips(urls),
    )

    internal fun withRenderer(wrap: (ScriptRenderer) -> ScriptRenderer): DomBackend = DomBackend(
        policy, wrap(renderer), fetch, allowUrl, allowExternalResource, proxy, configureNavigation, skippedResources,
    )

    internal suspend fun renderMeasured(request: BrowserRequest, capture: RenderCapture): BrowserSnapshot =
        render(request.snapshot(), capture)

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "DOM",
        actions = BrowserAction.entries.toSet(),
        navigation = NavigationCapabilities(BrowserSupport.CONDITIONAL),
        proxy = proxy,
        requestHeaders = true,
    )

    override suspend fun render(request: BrowserRequest): BrowserSnapshot = render(request.snapshot(), null)

    /** Capture the bounded responses of this call in memory. Regular [render] does not retain them. */
    public suspend fun renderWithTrace(request: BrowserRequest): DomTrace {
        val trace = TraceRecorder()
        val snapshot = render(request.snapshot(), trace)
        return DomTrace(snapshot, trace.responses.toList(), trace.errors.toList())
    }

    /**
     * Run one normal render and return a bounded, in-memory manifest instead of its snapshot.
     * [source] is a public identifier matching `[A-Za-z][A-Za-z0-9._-]{0,63}`. [maxBytes] limits
     * total retained bodies to 0..16 MiB. Ineligible hops are marked and never sent to [approve].
     * Returning true explicitly retains the whole candidate, including its URL, headers and body.
     * Inspect all three before approving. The default retains no content.
     *
     * The browser still performs its configured actions. Approval controls only retention.
     * Normal render failures and cancellation propagate without returning a partial manifest.
     * A failing [approve] is not retried. Ordinary exceptions are wrapped in [BrowserFailure]
     * with the original cause. Cancellation and the browser deadline still apply.
     * @throws IllegalArgumentException for an invalid source ID or byte budget.
     */
    public suspend fun record(
        request: BrowserRequest,
        source: String,
        maxBytes: Int = MAX_SESSION_BYTES,
        approve: (DomRecordedHop) -> Boolean = { false },
    ): DomRecording {
        val recorder = FixtureRecorder(source, maxBytes, approve)
        val input = request.snapshot()
        val passive = input.passive()
        val initial = initialRequest(input, configureNavigation)
        render(input, recorder, initial)
        return recorder.finish(policy, passive, initial.followRedirects)
    }

    /**
     * Execute an approved, complete [recording] with this renderer and its URL restrictions.
     * Only trusted fixtures and renderers are suitable. Scripts run again in a fresh session.
     * The recorded redirect setting applies. The live transport and navigation template
     * are never called. Supply the original URL and optionally CSS waits. Proxies, headers,
     * other actions and write-enabled policies are incompatible. The recording can be
     * used again, starting at its first hop.
     *
     * @throws BrowserFailure if the fixture is incompatible or requests differ in kind, order or count.
     * @throws BrowserTimeout if the request deadline expires.
     */
    public suspend fun replay(request: BrowserRequest, recording: DomRecording): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        require(input.steps.size <= WorkerWire.ACTIONS) { "Too many browser actions" }
        return withBrowserDeadline(input.timeout) {
            val replay = FixtureReplay.open(recording, policy, input)
            skippedResources.requireCompatible(recording)
            val initial = Request(url = input.url, timeout = input.timeout, followRedirects = recording.followRedirects)
            val session = NavigationSession(
                initial, null, allowExternalResource, SessionRequests(replay, skippedResources), policy, allowUrl,
            )
            val result = session.browse(renderer, policy, input.steps)
            replay.finish()
            result
        }
    }

    private suspend fun render(
        input: BrowserRequest,
        capture: RenderCapture?,
        initial: Request = initialRequest(input, configureNavigation),
    ): BrowserSnapshot = withBrowserDeadline(input.timeout) {
        val session = NavigationSession(
            initial, fetch, allowExternalResource, SessionRequests(capture, skippedResources), policy, allowUrl,
        )
        session.browse(renderer, policy, input.steps)
    }

    /** Render supplied HTML offline. [timeout] must be a positive whole number of milliseconds. */
    public suspend fun renderHtml(html: String, timeout: Duration = 5.seconds): String {
        requestTimeoutMillis(timeout)
        return withBrowserDeadline(timeout) {
            val url = "https://inline.invalid/"
            val session = NavigationSession(Request(url = url), fetch, policy = policy) { false }
            renderer.render(url, html, emptyList(), session.services(Url(url))).html
        }
    }
}

private fun DomBackend.initialRequest(input: BrowserRequest, configureNavigation: Request.() -> Unit): Request {
    input.validate()
    val mode = capabilities(input.steps)
    mode.validate(input)
    require(input.steps.size <= WorkerWire.ACTIONS) { "Too many browser actions" }
    val options = Request().apply(configureNavigation)
    require(options.proxyConfig == null) { "Select the proxy on BrowserRequest" }
    val headers = buildHeaders(emptyMap()) {
        options.headers.forEach { [name, value] -> name to value }
        input.headers.forEach { [name, value] -> name to value }
    }
    mode.validate(input.copy(headers = headers))
    return options.copy(
        url = input.url, timeout = input.timeout, proxyConfig = input.proxyConfig,
        cookies = options.cookies.toMap(), headers = headers,
    )
}

private suspend fun NavigationSession.browse(
    renderer: ScriptRenderer,
    policy: ResourcePolicy,
    steps: List<BrowserStep>,
): BrowserSnapshot {
    var next: Url? = null
    var pending = steps
    repeat(MAX_DOCUMENTS) {
        (val url, val response) = navigate(next)
        val location = url.pageUrl()
        val responseUrl = location.substringBefore('#')
        val type = response.contentType?.substringBefore(';')?.trim()
        if (type != null && !type.equals("text/html", ignoreCase = true)) {
            requireBrowser(pending.isEmpty(), "Actions require HTML")
            return BrowserSnapshot(response.body, location, response.navigation(responseUrl))
        }
        val headers = response.headerValues("Content-Security-Policy")
        val result = renderer.render(location, response.body, pending, services(url, headers))
        if (result.scriptErrors.isNotEmpty()) replay?.rejectResponse("script failed")
        trace?.errors?.addAll(result.scriptErrors)
        val finalUrl = address(result.url)
        requireBrowser(url.sameOrigin(finalUrl), "Invalid history origin")
        val move = result.navigation
        if (move == null) {
            val navigation = if (responseUrl == finalUrl.networkUrl) response.navigation(responseUrl) else null
            return BrowserSnapshot(result.html, result.url, navigation)
        }
        requireBrowser(move.completedSteps in 0..pending.size, "Invalid action continuation")
        val destination = address(move.destination)
        requireBrowser(
            policy != ResourcePolicy.SAME_ORIGIN || url.sameOrigin(destination),
            "Cross-origin action navigation",
        )
        pending = pending.drop(move.completedSteps)
        next = destination
    }
    throw BrowserFailure("Document navigation limit exceeded")
}

private const val MAX_DOCUMENTS = 8

private fun SkrapeResponse.navigation(location: String): Navigation = Navigation(
    status.code,
    status.message,
    headers.flatMap { (val key, val value) -> value.map { key to it } },
    responseUrl = location,
)

// A user-supplied transport or renderer can throw platform-specific exceptions.
@Suppress("TooGenericExceptionCaught")
internal suspend fun <T : Any> withBrowserDeadline(
    timeout: Duration,
    clock: TimeSource = TimeSource.Monotonic,
    block: suspend () -> T,
): T {
    // A worker can finish or hit its own script limit before a delayed timeout callback runs.
    val deadline = clock.markNow() + timeout
    val result = try {
        withTimeoutOrNull(timeout) { block() }
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        throw failure.asBrowserException(deadline.hasPassedNow())
    }
    currentCoroutineContext().ensureActive()
    if (result == null || deadline.hasPassedNow()) throw BrowserTimeout("Browser deadline exceeded")
    return result
}

private fun Exception.asBrowserException(expired: Boolean): Exception = when {
    this is CancellationException || this is BrowserTimeout -> this
    this is SkrapeTimeoutException || expired -> BrowserTimeout("Browser deadline exceeded", this)
    this is BrowserFailure -> this
    else -> BrowserFailure("Browser session failed", this)
}
