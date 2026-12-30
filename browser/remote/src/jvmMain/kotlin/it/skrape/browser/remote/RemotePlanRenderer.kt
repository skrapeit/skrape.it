package it.skrape.browser.remote

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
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
public class RemotePlanRenderer(
    private val backend: BrowserPlanExecutor,
    bearerToken: String,
    private val allowPlan: (BrowserPlan) -> Boolean,
    private val maxTimeout: Duration = 30.seconds,
    maxConcurrentRenders: Int = 2,
) : HttpHandler {
    private val endpoint = RendererEndpoint(bearerToken, maxConcurrentRenders, ::capabilities, ::submit)

    init {
        requestTimeoutMillis(maxTimeout)
    }

    override fun handle(exchange: HttpExchange): Unit = endpoint.handle(exchange)

    @Suppress("TooGenericExceptionCaught")
    private fun capabilities(): Reply = try {
        Reply(HttpURLConnection.HTTP_OK, backend.advertise(maxTimeout))
    } catch (_: Exception) {
        Reply(HttpURLConnection.HTTP_BAD_GATEWAY)
    }

    private fun submit(payload: ByteArray): Reply = try {
        val start = TimeSource.Monotonic.markNow()
        val plan = decodePlan(payload.decodeToString(throwOnInvalidSequence = true))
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
            val snapshot = runBlocking {
                withTimeoutOrNull(budget.remaining()) {
                    val request = plan.request.copy(timeout = budget.remaining())
                    backend.execute(BrowserPlan(request, plan.operations))
                }
            }
            if (snapshot == null) {
                Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
            } else {
                // A blocking executor can prevent the timeout callback from running.
                budget.remaining()
                val body = encodeSnapshot(snapshot, PLAN_VERSION)
                budget.remaining()
                Reply(HttpURLConnection.HTTP_OK, body)
            }
        }
    } catch (error: UnsupportedBrowserOperation) {
        rejected(error.stepIndex, "unsupported")
    } catch (_: UnsupportedBrowserOption) {
        Reply(HTTP_UNSUPPORTED_OPTION)
    } catch (_: BrowserTimeout) {
        Reply(HttpURLConnection.HTTP_GATEWAY_TIMEOUT)
    } catch (_: Exception) {
        Reply(HttpURLConnection.HTTP_BAD_GATEWAY)
    }

    private fun rejected(index: Int, reason: String) = Reply(HTTP_UNSUPPORTED_ACTION, planRejection(index, reason))
}
