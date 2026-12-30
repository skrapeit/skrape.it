package it.skrape.browser.remote

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpHandler
import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserEvaluation
import it.skrape.browser.BrowserEvaluationException
import it.skrape.browser.BrowserEvaluator
import it.skrape.browser.BrowserExpression
import it.skrape.browser.evaluate
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserPlanExecutor
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.plan
import it.skrape.browser.render
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.isTrue
import strikt.assertions.message

class RemotePlanRendererTest {
    private val request = BrowserRequest(TARGET)

    @Test
    suspend fun rendersOneOrderedPlanAndPreservesTheResponse() {
        val engine = PlanEngine()
        val handler = RemotePlanRenderer(engine, TOKEN, { it.request.url == TARGET })
        withEndpoint(handler) { endpoint ->
            val snapshot = RemotePlanBackend(endpoint, TOKEN).render(request.plan {
                waitFor("#size")
                fill("#size", "M")
                press(Key.Enter)
                click("#buy")
                waitForText("#price", "new: \"12\"", partial = true)
                waitForCount(".old", 0)
                waitForAttribute("#status", "data-done", "")
                waitForVisible("#updated")
                waitForHidden("#spinner")
            })
            expectThat(snapshot).isEqualTo(PAGE)
        }
        val received = engine.plans.single()
        expectThat(received.actionRequest().steps).isEqualTo(
            listOf(
                BrowserStep.WaitFor("#size"), BrowserStep.Fill("#size", "M"),
                BrowserStep.Press(Key.Enter), BrowserStep.Click("#buy"),
            ),
        )
        val operations = received.operations
        val text = operations[4] as BrowserCondition.Text
        expectThat(text.value).isEqualTo("new: \"12\"")
        expectThat(text.partial).isTrue()
        expectThat((operations[5] as BrowserCondition.Count).count).isEqualTo(0)
        val attribute = operations[6] as BrowserCondition.Attribute
        expectThat(attribute.name).isEqualTo("data-done")
        expectThat(attribute.value).isEqualTo("")
        expectThat(operations.drop(7).map { (it as BrowserCondition.Visibility).visible })
            .isEqualTo(listOf(true, false))
    }

    @Test
    suspend fun ordinaryRequestsUseTheSameAuthenticatedPlanEndpoint() {
        val engine = PlanEngine()
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { it.request.url == TARGET })) { endpoint ->
            val job = request.copy(steps = listOf(BrowserStep.Click("button")))
            expectThat(RemotePlanBackend(endpoint, TOKEN).render(job)).isEqualTo(PAGE)
            expectThrows<BrowserFailure> { RemotePlanBackend(endpoint, "wrong").render(job) }
                .message.isNotNull().contains("401")
            expectThrows<BrowserFailure> { RemotePlanBackend(endpoint, TOKEN).render(job.copy(url = OTHER)) }
                .message.isNotNull().contains("403")
        }
        val operation = engine.plans.single().operations.single() as BrowserOperation.Action
        expectThat(operation.step).isEqualTo(BrowserStep.Click("button"))
    }

    @Test
    suspend fun executesOnlyTheServerConfiguredExpressionAfterApproval() {
        val source = BrowserExpression("privateSource()", "privatePredicate()")
        val backend = Evaluator(source)
        val handler = RemotePlanRenderer(backend, source, TOKEN, { it.request.url == TARGET })
        withEndpoint(handler) { endpoint ->
            val client = RemotePlanBackend(endpoint, TOKEN)
            expectThrows<BrowserFailure> { client.readResult(BrowserRequest(OTHER).plan {}) }
                .message.isNotNull().contains("403")
            expectThrows<BrowserFailure> { RemotePlanBackend(endpoint, "wrong").readResult(changePrice()) }
                .message.isNotNull().contains("401")
            expectThrows<UnsupportedBrowserOption> { client.evaluate(changePrice(), "private") }
            expectThrows<UnsupportedBrowserOperation> { client.readResult(request.plan { javascript("private") }) }
            expectThrows<UnsupportedBrowserOption> { client.render(changePrice()) }
            val result = client.readResult(changePrice())
            expectThat(result.snapshot).isEqualTo(PAGE)
            expectThat(result.stepIndex).isEqualTo(3)
            repeat(2) { expectThat(result.json).isEqualTo("""{"price":499}""") }
        }
        expectThat(backend.calls.get()).isEqualTo(1)
    }

    @Test
    fun refusesResultRequestsOnAnOrdinaryRendererEvenWhenTheBackendCanEvaluate() {
        val engine = Evaluator(BrowserExpression("null"))
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            expectThrows<UnsupportedBrowserOption> { RemotePlanBackend(endpoint, TOKEN).readResult(changePrice()) }
        }
        expectThat(engine.calls.get()).isEqualTo(0)
    }

    @Test
    fun rejectsInjectedSourceBeforeExecutingEvenOneClick() {
        val source = BrowserExpression("privateSource()")
        val engine = Evaluator(source)
        withEndpoint(RemotePlanRenderer(engine, source, TOKEN, { true })) { endpoint ->
            val click = """{"type":"action.click@1","selector":"#go"}"""
            val plan = """{"version":3,"url":"$TARGET","timeoutMillis":5000,"operations":[$click]"""
            for (extra in listOf(""" "result":"result.json@1","expression":"private" """, """ "result":"private" """)) {
                val post = HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $TOKEN")
                    .POST(HttpRequest.BodyPublishers.ofString("$plan,$extra}")).build()
                val response = HttpClient.newHttpClient().send(post, HttpResponse.BodyHandlers.ofString())
                expectThat(response.statusCode()).isEqualTo(400)
            }
        }
        expectThat(engine.calls.get()).isEqualTo(0)
    }

    @Test
    fun preservesTheBoundedEvaluationFailureWithoutExposingTheSource() {
        val source = BrowserExpression("secret")
        val engine = Evaluator(source, fail = true)
        withEndpoint(RemotePlanRenderer(engine, source, TOKEN, { true })) { endpoint ->
            expectThrows<BrowserEvaluationException> { RemotePlanBackend(endpoint, TOKEN).readResult(changePrice()) }
                .message.isEqualTo("Browser evaluation failed at step 3 (CYCLE)")
        }
        expectThat(engine.calls.get()).isEqualTo(1)
    }

    @Test
    fun rejectsScriptsAndOriginOptionsBeforeLookingUpCapabilities() {
        val requests = AtomicInteger()
        withEndpoint({ requests.incrementAndGet(); it.close() }) { endpoint ->
            val client = RemotePlanBackend(endpoint, TOKEN)
            expectThrows<UnsupportedBrowserOperation> {
                client.execute(request.plan { click("#go"); javascript("private") })
            }.message.isEqualTo("Unsupported browser operation at step 2 (JAVASCRIPT)")
            expectThrows<UnsupportedBrowserOption> { client.render(request.copy(proxyProfile = "private")) }
            expectThrows<UnsupportedBrowserOption> { client.render(request.copy(headers = mapOf("X-Site" to "key"))) }
        }
        expectThat(requests.get()).isEqualTo(0)
    }

    @Test
    fun neverFallsBackToAnOlderRenderer() {
        val calls = AtomicInteger()
        val v1 = RemoteRenderer({ calls.incrementAndGet(); PAGE }, TOKEN, { true })
        withEndpoint(v1) { endpoint ->
            expectThrows<BrowserFailure> { RemotePlanBackend(endpoint, TOKEN).render(request) }
                .message.isNotNull().contains("405")
        }
        expectThat(calls.get()).isEqualTo(0)
    }

    @Test
    fun neverOffersOrExecutesAnUndeclaredRemoteAction() {
        val engine = PlanEngine(actions = null)
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            val click = """{"type":"action.click@1","selector":"#go"}"""
            val body = """{"version":3,"url":"$TARGET","timeoutMillis":5000,"operations":[$click]}"""
            val http = HttpClient.newHttpClient()
            val request = HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $TOKEN")
            val offer = http.send(request.GET().build(), HttpResponse.BodyHandlers.ofString())
            expectThat(offer.statusCode()).isEqualTo(200)
            expectThat(offer.body().contains("action.")).isEqualTo(false)
            val response = http.send(
                request.POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString(),
            )
            expectThat(response.statusCode()).isEqualTo(422)
            expectThat(response.body()).isEqualTo("""{"version":3,"index":0,"reason":"unsupported"}""")
        }
        expectThat(engine.plans.size).isEqualTo(0)
    }

    @Test
    fun rejectsAnUnknownRevisionBeforeSubmittingAnyAction() {
        val methods = CopyOnWriteArrayList<String>()
        withEndpoint({ exchange ->
            methods += exchange.requestMethod
            exchange.sendJson(200, OFFER.replace("condition.text@1", "condition.text@2"))
        }) { endpoint ->
            expectThrows<UnsupportedBrowserOperation> { RemotePlanBackend(endpoint, TOKEN).execute(changePrice()) }
                .message.isEqualTo("Unsupported browser operation at step 2 (condition.text@1)")
        }
        expectThat(methods.toList()).isEqualTo(listOf("GET"))
    }

    @Test
    fun rechecksTheCompletePlanWhenTheServerLosesSupportAfterLookup() {
        val checks = AtomicInteger()
        val engine = PlanEngine(conditions = {
            if (checks.incrementAndGet() == 1) setOf("condition.text@1") else emptySet()
        })
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            expectThrows<UnsupportedBrowserOperation> { RemotePlanBackend(endpoint, TOKEN).execute(changePrice()) }
                .message.isEqualTo("Unsupported browser operation at step 2 (condition.text@1)")
        }
        expectThat(checks.get()).isEqualTo(2)
        expectThat(engine.plans.size).isEqualTo(0)
    }

    @Test
    fun rejectsResultsAndFailuresAtStepsOutsideTheAdvertisedRead() {
        fun invalid(steps: Int, status: Int, body: String) {
            val fields = """"resultSteps":$steps,"capabilities":["result.json@1","""
            val offer = OFFER.replace(""""capabilities":[""", fields)
                .replace("64,", "${64 - steps},")
            withEndpoint({ exchange ->
                if (exchange.requestMethod == "GET") exchange.sendJson(200, offer) else exchange.sendJson(status, body)
            }) { endpoint ->
                expectThrows<BrowserFailure> { RemotePlanBackend(endpoint, TOKEN).readResult(request.plan {}) }
                    .message.isEqualTo("Remote renderer returned an invalid v3 response")
            }
        }
        fun reply(index: Int) = """{"version":3,"url":"$TARGET","html":"","result":{"index":$index,"json":"1"}}"""
        invalid(1, 200, reply(1))
        invalid(2, 200, reply(0))
        invalid(1, 422, """{"version":3,"index":1,"reason":"SCRIPT"}""")
        invalid(2, 422, """{"version":3,"index":0,"reason":"CYCLE"}""")
        invalid(1, 422, """{"version":3,"index":0,"reason":"INVALID_PREDICATE"}""")
    }

    @Test
    fun rejectsInvalidResponseIndexesWithoutExposingTheRemoteBody() {
        val body = """{"version":3,"index":2,"reason":"private"}"""
        withEndpoint({ exchange ->
            if (exchange.requestMethod == "GET") exchange.sendJson(200, OFFER) else exchange.sendJson(422, body)
        }) { endpoint ->
            expectThrows<BrowserFailure> { RemotePlanBackend(endpoint, TOKEN).execute(changePrice()) }
                .message.isEqualTo("Remote renderer returned an invalid v3 response")
        }
    }

    @Test
    fun preservesTheOriginalIndexWhenAnEngineRejectsAnOversizedOperation() {
        val engine = PlanEngine { plan -> throw UnsupportedBrowserOperation(1, plan.operations[1]) }
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            val plan = request.plan { click("#go"); fill("input", "a".repeat(16_384)) }
            expectThrows<UnsupportedBrowserOperation> { RemotePlanBackend(endpoint, TOKEN).render(plan) }
                .message.isEqualTo("Unsupported browser operation at step 2 (FILL)")
        }
        expectThat(engine.plans.size).isEqualTo(1)
    }

    @Test
    fun refusesALateResultEvenIfTheEngineBlocksTimeoutDispatch() {
        val engine = PlanEngine {
            Thread.sleep(300)
            PAGE
        }
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            val body = """{"version":3,"url":"$TARGET","timeoutMillis":150,"operations":[]}"""
            val post = HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $TOKEN")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build()
            val response = HttpClient.newHttpClient().send(post, HttpResponse.BodyHandlers.ofString())
            expectThat(response.statusCode()).isEqualTo(504)
        }
        expectThat(engine.plans.size).isEqualTo(1)
    }

    @Test
    fun propagatesAnEngineTimeoutWithoutEchoingTheSelectorOrRetrying() {
        val engine = PlanEngine { throw BrowserTimeout("private") }
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            expectThrows<BrowserTimeout> { RemotePlanBackend(endpoint, TOKEN).execute(changePrice()) }
                .message.isEqualTo("Remote browser plan timed out")
        }
        expectThat(engine.plans.size).isEqualTo(1)
    }

    @Test
    fun rejectsMalformedAndPrivilegedRequestsWithoutExecutingTheFirstClick() {
        val engine = PlanEngine()
        withEndpoint(RemotePlanRenderer(engine, TOKEN, { true })) { endpoint ->
            val client = HttpClient.newHttpClient()
            fun post(body: String, token: String = TOKEN): HttpResponse<String> = client.send(
                HttpRequest.newBuilder(URI(endpoint)).header("Authorization", "Bearer $token")
                    .POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            val prefix = """{"version":3,"url":"$TARGET","timeoutMillis":5000,"operations":["""
            val click = """{"type":"action.click@1","selector":"#go"}"""
            expectThat(post("$prefix$click]}", "wrong").statusCode()).isEqualTo(401)
            expectThat(post("$prefix$click],\"headers\":{}}").statusCode()).isEqualTo(400)
            expectThat(post("$prefix$click],\"version\":3}").statusCode()).isEqualTo(400)
            expectThat(post("$prefix$click]}".replace("\"version\":3", "\"version\":2")).statusCode()).isEqualTo(400)
            expectThat(post("x".repeat(65537)).statusCode()).isEqualTo(413)
            val script = """{"type":"action.javascript@1","source":"private"}"""
            val unsupported = post("$prefix$click,$script]}")
            expectThat(unsupported.statusCode()).isEqualTo(422)
            expectThat(unsupported.body()).isEqualTo("""{"version":3,"index":1,"reason":"unsupported"}""")
            val invalid = post("""$prefix$click,{"type":"action.click@1","selector":"#go","value":"private"}]}""")
            expectThat(invalid.statusCode()).isEqualTo(422)
            expectThat(invalid.body()).isEqualTo("""{"version":3,"index":1,"reason":"invalid"}""")
        }
        expectThat(engine.plans.size).isEqualTo(0)
    }

    private fun changePrice() = request.plan {
        click("#submit")
        waitForText("#secret", "private")
    }

    private class Evaluator(
        private val trusted: BrowserExpression,
        private val fail: Boolean = false,
    ) : BrowserEvaluator, BrowserPlanExecutor by PlanEngine() {
        val calls = AtomicInteger()
        override val supportedEvaluations = setOf("result.json@1", "condition.predicate@1")

        override suspend fun evaluate(plan: BrowserPlan, source: BrowserExpression): BrowserEvaluation {
            calls.incrementAndGet()
            check(source === trusted)
            val index = source.resultIndex(plan)
            if (fail) throw BrowserEvaluationException(BrowserEvaluationException.Reason.CYCLE, index)
            return BrowserEvaluation(PAGE, """{"price":499}""", index)
        }
    }

    private class PlanEngine(
        private val actions: Set<BrowserAction>? = planActions.keys,
        private val conditions: () -> Set<String> = { planConditions },
        private val result: suspend (BrowserPlan) -> BrowserSnapshot = { PAGE },
    ) : BrowserPlanExecutor {
        val plans = CopyOnWriteArrayList<BrowserPlan>()
        override fun capabilities(steps: List<BrowserStep>) = BrowserCapabilities("Test", actions)
        override val supportedConditions get() = conditions()
        override suspend fun render(request: BrowserRequest): BrowserSnapshot = error("Unexpected legacy render")

        override suspend fun execute(plan: BrowserPlan): BrowserSnapshot {
            plans += plan
            return result(plan)
        }
    }

    private inline fun withEndpoint(handler: HttpHandler, block: (String) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/plan", handler)
        server.start()
        try {
            block("http://127.0.0.1:${server.address.port}/plan")
        } finally {
            server.stop(0)
        }
    }

    private fun HttpExchange.sendJson(status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        responseHeaders.set("Content-Type", "application/json")
        sendResponseHeaders(status, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }
}

private const val TARGET = "https://example.test/"
private const val OTHER = "https://other.example/"
private const val TOKEN = "plan-fixture"
private const val OFFER = """{"version":3,"maxOperations":64,"maxBytes":65536,"maxTimeoutMillis":30000,
    "capabilities":["action.click@1","condition.text@1","unknown@9"]}"""
private val PAGE = BrowserSnapshot("<p>new</p>", TARGET, Navigation(200))
