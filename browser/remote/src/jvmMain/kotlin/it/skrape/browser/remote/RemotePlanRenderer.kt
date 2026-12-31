package it.skrape.browser.remote

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import it.skrape.browser.BrowserEvaluationException
import it.skrape.browser.BrowserEvaluator
import it.skrape.browser.BrowserExpression
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.fetcher.requestTimeoutMillis
import java.net.HttpURLConnection
import java.nio.charset.CharacterCodingException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Mount on a dedicated v3 endpoint for trusted clients. An authenticated GET advertises supported
 * operations without rendering. POST accepts a plan of up to 64 operations and 64 KiB.
 *
 * The supplied [allowPlan] must approve the URL and all operations before the [backend] runs.
 * Browser navigation and subresources still need network-level controls. A nonblank [bearerToken]
 * is required. [maxTimeout] defaults to 30 seconds and [maxConcurrentRenders] to two requests.
 * An unsupported operation returns a zero-based index with HTTP 422. A timeout returns HTTP 504.
 */
public class RemotePlanRenderer private constructor(
    private val backend: BrowserPlanExecutor,
    bearerToken: String,
    private val allowPlan: (BrowserPlan) -> Boolean,
    private val maxTimeout: Duration,
    maxConcurrentRenders: Int,
    private val evaluation: BrowserExpression?,
) : HttpHandler {
    /** Serve ordinary plans. Result requests are always rejected in this mode. */
    public constructor(
        backend: BrowserPlanExecutor,
        bearerToken: String,
        allowPlan: (BrowserPlan) -> Boolean,
        maxTimeout: Duration = 30.seconds,
        maxConcurrentRenders: Int = 2,
    ) : this(backend, bearerToken, allowPlan, maxTimeout, maxConcurrentRenders, null)

    /**
     * Opt into a dedicated result endpoint. Only the server chooses [evaluation].
     * Require an explicit result request and approve every target and action with [allowPlan].
     * Never point a trusted expression at untrusted content or expose this handler publicly.
     */
    public constructor(
        backend: BrowserEvaluator,
        evaluation: BrowserExpression,
        bearerToken: String,
        allowPlan: (BrowserPlan) -> Boolean,
        maxTimeout: Duration = 30.seconds,
        maxConcurrentRenders: Int = 2,
    ) : this(backend, bearerToken, allowPlan, maxTimeout, maxConcurrentRenders, evaluation)

    private val endpoint = RendererEndpoint(bearerToken, maxConcurrentRenders, ::capabilities, ::submit)

    init {
        requestTimeoutMillis(maxTimeout)
        evaluation?.requireSupport(backend)
    }

    override fun handle(exchange: HttpExchange): Unit = endpoint.handle(exchange)

    @Suppress("TooGenericExceptionCaught")
    private fun capabilities(): Reply = try {
        evaluation?.requireSupport(backend)
        Reply(HttpURLConnection.HTTP_OK, backend.advertise(maxTimeout, evaluation))
    } catch (_: Exception) {
        Reply(HttpURLConnection.HTTP_BAD_GATEWAY)
    }

    private fun submit(payload: ByteArray): Reply = try {
        val start = TimeSource.Monotonic.markNow()
        val plan = decodePlan(payload.decodeToString(throwOnInvalidSequence = true), evaluation)
        require(plan.request.timeout <= maxTimeout)
        render(plan, PlanBudget(plan.request.timeout, start))
    } catch (_: CharacterCodingException) {
        Reply(HttpURLConnection.HTTP_BAD_REQUEST)
    } catch (error: InvalidPlanOperation) {
        rejected(error.index, "invalid")
    } catch (error: UnsupportedBrowserOperation) {
        rejected(error.stepIndex, "unsupported")
    } catch (_: IllegalArgumentException) {
        Reply(HttpURLConnection.HTTP_BAD_REQUEST)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun render(plan: BrowserPlan, budget: PlanBudget): Reply = try {
        if (!allowPlan(plan)) {
            Reply(HttpURLConnection.HTTP_FORBIDDEN)
        } else {
            // The lookup is advisory. Validate this exact sequence against the current engine mode.
            plan.validateFor(backend)
            evaluation?.validateFor(plan, backend)
            val body = runBlocking {
                withTimeoutOrNull(budget.remaining()) {
                    val request = plan.request.copy(timeout = budget.remaining())
                    execute(BrowserPlan(request, plan.operations), budget)
                }
            }
            if (body == null) {
                Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
            } else {
                // A blocking executor can prevent the timeout callback from running.
                budget.remaining()
                Reply(HttpURLConnection.HTTP_OK, body)
            }
        }
    } catch (error: UnsupportedBrowserOperation) {
        rejected(error.stepIndex, "unsupported")
    } catch (error: BrowserEvaluationException) {
        rejected(error.stepIndex, error.reason.name)
    } catch (_: UnsupportedBrowserOption) {
        Reply(HTTP_UNSUPPORTED_OPTION)
    } catch (_: BrowserTimeout) {
        Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
    } catch (_: Exception) {
        Reply(HttpURLConnection.HTTP_BAD_GATEWAY)
    }

    private suspend fun execute(plan: BrowserPlan, budget: PlanBudget): String {
        val result = evaluation?.let { (backend as BrowserEvaluator).evaluate(plan, it) }
        val snapshot = result?.snapshot ?: backend.execute(plan)
        budget.remaining()
        return encodeSnapshot(snapshot, PLAN_VERSION, result)
    }

    private fun rejected(index: Int, reason: String) = Reply(HTTP_UNSUPPORTED_ACTION, planRejection(index, reason))
}
