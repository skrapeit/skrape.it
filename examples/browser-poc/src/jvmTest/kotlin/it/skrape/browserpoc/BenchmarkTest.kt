package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.fixtures.TodoMvc
import it.skrape.selects.ElementNotFoundException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.*
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isA
import strikt.assertions.isEqualTo

class BenchmarkTest {
    private val smoke = smokeCases("http://127.0.0.1")
    private val todos = todoCases("http://127.0.0.1")

    @Test
    fun `one measured round includes each fixture and rotates engine order`() {
        val engines = listOf("dom", "chromium", "blood")
        expectThat(smoke.size).isEqualTo(7)
        expectThat(todos.map { it.name }).isEqualTo(TodoMvc.apps.keys.map { "todo-$it" })
        expectThat((smoke + todos).map { it.name }.toSet().size).isEqualTo(20)
        expectThat((0..2).map { rotated(engines, it).first() }).isEqualTo(engines)
        expectThat(rotated(engines, 3)).isEqualTo(engines)
    }

    @Test
    fun `jquery waits for its handlers before typing and submits only once`() {
        val steps = todos.single { it.name == "todo-jquery" }.request.steps
        expectThat(steps.first()).isEqualTo(BrowserStep.WaitFor("#appIsReady"))
        expectThat(steps[1]).isA<BrowserStep.Fill>()
        expectThat(steps.count { it is BrowserStep.Press }).isEqualTo(1)
    }

    @Test
    fun `a reopened title without a completed state cannot pass`() {
        val incomplete = BrowserSnapshot(
            "<html data-todo-created='1' data-todo-reopened='1'><title>Reopened</title></html>", "http://127.0.0.1",
        )
        expectThrows<ElementNotFoundException> { todos.first().verify(incomplete) }
        todos.first().verify(incomplete.copy(html = incomplete.html.replace("<html ", "<html data-todo-completed='0' ")))
    }

    @Test
    suspend fun `only the negative case accepts a selector timeout and no case swallows cancellation`() {
        val late = BrowserBackend { throw BrowserTimeout("late") }
        val other = BrowserBackend { throw BrowserFailure("renderer unavailable") }
        val wrongPage = BrowserBackend { BrowserSnapshot("<h1>stale</h1>", it.url) }
        val cancelled = BrowserBackend { throw CancellationException() }
        val negative = smoke.single { it.name == "missing-selector" }
        expectThat(runCase(late, negative)["status"]).isEqualTo(JsonPrimitive("timeout"))
        MissingPage().use { page ->
            val armed = smokeCases("http://127.0.0.1", page).last()
            val reached = BrowserBackend {
                page.hits.incrementAndGet()
                throw BrowserTimeout("waiting")
            }
            expectThat(runCase(reached, armed)["status"]).isEqualTo(JsonPrimitive("expected-timeout"))
            expectThat(runCase(late, armed)["status"]).isEqualTo(JsonPrimitive("timeout"))
        }
        expectThat(runCase(late, smoke.first())["status"]).isEqualTo(JsonPrimitive("timeout"))
        for (engine in listOf(other, wrongPage)) {
            expectThat(runCase(engine, negative)["status"]).isEqualTo(JsonPrimitive("failure"))
        }
        expectThrows<CancellationException> { runCase(cancelled, negative) }
    }

    @Test
    fun `failed cases remain visible without diluting latency percentiles`() {
        fun row(status: String, ms: Int, phase: String = "measured") = buildJsonObject {
            put("phase", phase)
            put("case", "static")
            put("engine", "dom")
            put("status", status)
            put("elapsedMs", ms)
        }
        val results = summarize(listOf(
            row("pass", 50), row("timeout", 5000), row("failure", 1), row("pass", 10), row("failure", 1, "warmup"),
        ))
        val measured = results[0].jsonObject
        expectThat(measured["attempts"]).isEqualTo(JsonPrimitive(4))
        expectThat(measured["successes"]).isEqualTo(JsonPrimitive(2))
        expectThat(measured["failures"]).isEqualTo(JsonPrimitive(2))
        expectThat(measured["timeouts"]).isEqualTo(JsonPrimitive(1))
        expectThat(measured["p50Ms"]).isEqualTo(JsonPrimitive(10.0))
        expectThat(measured["p95Ms"]).isEqualTo(JsonPrimitive(50.0))
        expectThat(measured["medianCpuMs"]).isEqualTo(JsonNull)
        expectThat(results[1].jsonObject["p50Ms"]).isEqualTo(JsonNull)
    }
}
