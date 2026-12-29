package it.skrape.browser.remote

import it.skrape.SkrapeTimeoutException
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.BrowserEvaluationException
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.plan
import it.skrape.browser.validate
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Send a plan to an authenticated v3 [endpoint] using a nonblank [bearerToken].
 * Each render checks the remote capabilities first. Both requests share the plan's timeout.
 * There is no downgrade, retry or support for scripts, proxies or page headers.
 *
 * Unsupported operations fail with [UnsupportedBrowserOperation] before execution.
 * A timeout raises [BrowserTimeout]. An incompatible server or malformed reply raises [BrowserFailure].
 * Cancelling the caller cannot revoke a plan already accepted by the server.
 */
public class RemotePlanBackend(
    private val endpoint: String,
    private val bearerToken: String,
) : BrowserPlanExecutor {
    init {
        BrowserRequest(endpoint).validate()
        require(bearerToken.isNotBlank()) { "Expected a non-empty renderer token" }
    }

    /** Conditions understood by this client. The selected server may support a subset. */
    override val supportedConditions: Set<String> get() = planConditions.toSet()

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities =
        BrowserCapabilities("Remote plan renderer", actions = planActions.keys.toSet())

    override suspend fun render(request: BrowserRequest): BrowserSnapshot = execute(request.plan {})

    override suspend fun execute(plan: BrowserPlan): BrowserSnapshot = submit(plan, readResult = false) { result, _ ->
        if ("navigation" in result) result.only("version", "url", "html", "navigation")
        else result.only("version", "url", "html")
        result.decodeSnapshot(PLAN_VERSION)
    }

    /**
     * Request the single result configured by the service operator. No expression or
     * predicate is accepted from the client. A normal v3 endpoint rejects this at lookup.
     */
    public suspend fun readResult(plan: BrowserPlan): BrowserEvaluation =
        submit(plan, readResult = true) { result, index -> result.decodeResult(requireNotNull(index)) }

    private suspend fun <T : Any> submit(
        plan: BrowserPlan,
        readResult: Boolean,
        decode: (JsonObject, Int?) -> T,
    ): T {
        val budget = PlanBudget(plan.request.timeout)
        plan.validateFor(this)
        return withTimeoutOrNull(budget.remaining()) {
            val offer = exchange(budget)
            val limits = checkedReply { plan.checkOffer(offer, readResult) }
            val body = plan.encodePlan(budget.remaining(), limits.maxBytes, readResult)
            val result = exchange(budget, body, plan, limits.resultIndex)
            val snapshot = checkedReply { decode(result, limits.resultIndex) }
            budget.remaining()
            snapshot
        } ?: throw BrowserTimeout(TIMEOUT_MESSAGE)
    }

    private suspend fun exchange(
        budget: PlanBudget,
        body: String? = null,
        plan: BrowserPlan? = null,
        resultIndex: Int? = null,
    ): JsonObject {
        val request = Request(
            url = endpoint,
            method = if (body == null) Method.GET else Method.POST,
            body = body,
            headers = mapOf("Authorization" to "Bearer $bearerToken", "Content-Type" to "application/json"),
            timeout = budget.remaining(),
            followRedirects = false,
        )
        val response = fetch(request)
        return when (val status = response.status.code) {
            OK -> checkedReply { planEnvelope(response.body) }
            HTTP_UNSUPPORTED_ACTION -> checkedReply {
                requireNotNull(plan).reject(planEnvelope(response.body), resultIndex)
            }
            TIMEOUT -> throw BrowserTimeout(TIMEOUT_MESSAGE)
            else -> throw BrowserFailure("Remote plan renderer returned HTTP $status")
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private suspend fun fetch(request: Request): SkrapeResponse = try {
        HttpFetcher.fetch(request)
    } catch (error: CancellationException) {
        throw error
    } catch (_: SkrapeTimeoutException) {
        throw BrowserTimeout(TIMEOUT_MESSAGE)
    } catch (_: Exception) {
        // Transport exceptions can include the endpoint and request headers.
        throw BrowserFailure("Could not reach the remote plan renderer")
    }
}

private fun BrowserPlan.reject(error: JsonObject, resultIndex: Int?): Nothing {
    error.only("version", "index", "reason")
    val index = error.integer("index")
    if (resultIndex != null && index in operations.size..resultIndex) {
        val reason = BrowserEvaluationException.Reason.valueOf(error.string("reason"))
        require(reason.validAt(index, resultIndex))
        throw BrowserEvaluationException(reason, index)
    }
    val operation = requireNotNull(operations.getOrNull(index))
    throw when (error.string("reason")) {
        "unsupported" -> UnsupportedBrowserOperation(index, operation)
        "invalid" -> BrowserFailure("Invalid remote operation at step ${index + 1} (${operation.identifier(index)})")
        else -> BrowserFailure("Remote renderer returned an invalid rejection")
    }
}

private inline fun <T> checkedReply(decode: () -> T): T = try {
    decode()
} catch (_: IllegalArgumentException) {
    throw BrowserFailure("Remote renderer returned an invalid v3 response")
} catch (_: IllegalStateException) {
    // The shared snapshot decoder uses JsonPrimitive.boolean for cookie flags.
    throw BrowserFailure("Remote renderer returned an invalid v3 response")
}

internal class PlanBudget(private val timeout: Duration, private val start: TimeMark = TimeSource.Monotonic.markNow()) {
    fun remaining(): Duration {
        val millis = timeout.inWholeMilliseconds - start.elapsedNow().inWholeMilliseconds
        if (millis <= 0) throw BrowserTimeout(TIMEOUT_MESSAGE)
        return millis.milliseconds
    }
}

private const val OK = 200
private const val TIMEOUT = 504
private const val TIMEOUT_MESSAGE = "Remote browser plan timed out"
