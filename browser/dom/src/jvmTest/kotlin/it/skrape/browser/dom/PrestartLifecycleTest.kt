package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.htmlDocument
import kotlinx.coroutines.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isTrue
import java.io.File
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Tag("dom-runtime")
internal class PrestartLifecycleTest {
    private val request = BrowserRequest("https://test.example.org/price")

    @Test
    suspend fun unusedWorkersAreReapedOnBothNormalAndExceptionalExit() {
        for (fail in listOf(false, true)) {
            val children = mutableListOf<ProcessHandle>()
            suspend fun trial() = withWorkerTrial(prestart = true, parallelism = 2) {
                children.addAll(workers())
                expectThat(children.size).isEqualTo(2)
                if (fail) error("stop the trial")
            }
            if (fail) expectThrows<IllegalStateException> { trial() } else trial()
            expectThat(children.any { it.isAlive }).isFalse()
            expectThat(workers().size).isEqualTo(0)
        }
    }

    @Test
    suspend fun aCrashedIdleChildIsDiscardedWithoutRetryingTheNavigation() {
        var requests = 0
        withWorkerTrial(prestart = true, parallelism = 1) { trial ->
            val backend = DomBackend(trial, {
                requests++
                response("<output>ok</output>")
            })
            val idle = workers().single()
            expectThat(idle.destroyForcibly()).isTrue()
            withTimeout(5.seconds) { while (idle.isAlive) delay(5) }
            expectThrows<BrowserFailure> { backend.render(request) }
            expectThat(requests).isEqualTo(1)
            backend.checkNextPage()
            expectThat(requests).isEqualTo(2)
        }
        expectThat(workers().size).isEqualTo(0)
    }

    @Test
    suspend fun cancellingAnActiveAndAQueuedCallLeavesExactlyOneNewWorker() {
        val sent = CompletableDeferred<Unit>()
        withWorkerTrial(prestart = true, parallelism = 1) { trial ->
            val child = workers().single()
            val backend = DomBackend(trial, {
                if (it.url.endsWith("/hold.js")) {
                    sent.complete(Unit)
                    awaitCancellation()
                }
                response("""<script src="/hold.js"></script>""")
            })
            coroutineScope {
                val active = async { backend.render(request) }
                withTimeout(5.seconds) { sent.await() }
                val queued = async(start = CoroutineStart.UNDISPATCHED) { backend.render(request) }
                queued.cancelAndJoin()
                expectThat(workers().single()).isEqualTo(child)
                active.cancelAndJoin()
            }
            trial.awaitIdle()
            expectThat(child.isAlive).isFalse()
            expectThat(workers().size).isEqualTo(1)
            cleanBackend(trial).checkNextPage()
        }
        expectThat(workers().size).isEqualTo(0)
    }

    @Test
    suspend fun concurrentRendersKeepCallerPoliciesAndRespectTheProcessLimitDuringRefill() {
        val identity = ThreadLocal<String>()
        withContext(identity.asContextElement("owner")) {
            withWorkerTrial(prestart = true, parallelism = 2) { trial ->
                val entered = List(3) { CompletableDeferred<Unit>() }
                val release = List(3) { CompletableDeferred<Unit>() }
                fun backend(index: Int) = DomBackend(
                    trial,
                    fetch = { call ->
                        check(identity.get() == "reader$index")
                        if (call.url == request.url) {
                            response("""<script src="/hold.js"></script>""")
                        } else {
                            entered[index].complete(Unit)
                            release[index].await()
                            check(identity.get() == "reader$index")
                            response("document.title = 'ok'")
                        }
                    },
                    allowUrl = { identity.get() == "reader$index" },
                )
                val before = workers().toSet()
                coroutineScope {
                    val calls = (0..2).map { index ->
                        async(identity.asContextElement("reader$index"), start = CoroutineStart.UNDISPATCHED) {
                            backend(index).render(request).htmlDocument { titleText }
                        }
                    }
                    withTimeout(5.seconds) { entered.take(2).awaitAll() }
                    expectThat(entered.last().isCompleted).isFalse()
                    expectThat(workers().toSet()).isEqualTo(before)
                    calls.first().cancelAndJoin()
                    withTimeout(5.seconds) { entered.last().await() }
                    val after = workers().toSet()
                    expectThat(after.size).isEqualTo(2)
                    expectThat(after.intersect(before).size).isEqualTo(1)
                    release.forEach { it.complete(Unit) }
                    expectThat(calls.drop(1).awaitAll()).isEqualTo(listOf("ok", "ok"))
                }
            }
        }
        expectThat(workers().size).isEqualTo(0)
    }

    @Test
    suspend fun aStalledResourceCannotOutliveTheBrowserDeadline() {
        for (prestart in listOf(false, true)) {
            withWorkerTrial(prestart, parallelism = 1) { trial ->
                var calls = 0
                val backend = DomBackend(trial, {
                    if (it.url.endsWith("/hold.js")) {
                        calls++
                        awaitCancellation()
                    }
                    response("""<script src="/hold.js"></script>""")
                })
                expectThrows<BrowserTimeout> { backend.render(request.copy(timeout = 750.milliseconds)) }
                expectThat(calls).isEqualTo(1)
                cleanBackend(trial).checkNextPage()
            }
            expectThat(workers().size).isEqualTo(0)
        }
    }

    @Test
    suspend fun aNonTerminatingScriptCannotKeepItsSlot() {
        withWorkerTrial(prestart = true, parallelism = 1) { trial ->
            val first = workers().single()
            val backend = DomBackend(trial, { response("<script>while (true) {}</script>") })
            // QuickJS reports interrupted page scripts in the trace and can still return a snapshot.
            expectThat(backend.renderWithTrace(request).scriptErrors.isNotEmpty()).isTrue()
            expectThat(first.isAlive).isFalse()
            trial.awaitIdle()
            val second = workers().single()
            expectThrows<BrowserTimeout> { backend.render(request.copy(timeout = 250.milliseconds)) }
            expectThat(second.isAlive).isFalse()
            cleanBackend(trial).checkNextPage()
        }
        expectThat(workers().size).isEqualTo(0)
    }

    private fun cleanBackend(renderer: ScriptRenderer) = DomBackend(renderer, { response("<output>ok</output>") })

    private suspend fun DomBackend.checkNextPage() {
        val value = render(request).htmlDocument { findSingle("output").text }
        expectThat(value).isEqualTo("ok")
    }

    // Only the current test JVM's directly launched, verified bundle executables are eligible.
    private fun workers(): List<ProcessHandle> = ProcessHandle.current().children().use { children ->
        children.filter { process ->
            val file = File(process.info().command().orElse(""))
            file.parentFile?.name?.startsWith("skrape-script-") == true &&
                file.name in setOf("macosArm64", "linuxArm64", "linuxX64")
        }.toList()
    }
}
