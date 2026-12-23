package it.skrape.browser.moli

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOption
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

// These tests inject a real worker pool so cancellation can interrupt a blocked native call.
@Suppress("InjectDispatcher")
class EmbeddedMoliTest {
    private val url = "https://example.test/"

    @Test
    suspend fun validatesOptionsAndCStringsBeforeOpeningAHandle() {
        val backend = EmbeddedMoli(RecordingRuntime(), Dispatchers.IO)
        val request = BrowserRequest(url)
        request.headers = mapOf("X-Example" to "one")
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        request.headers = emptyMap()
        request.proxy = "http://proxy.test:8080"
        expectThrows<UnsupportedBrowserOption> { backend.render(request) }
        expectThrows<IllegalArgumentException> {
            backend.render(BrowserRequest(url, listOf(BrowserStep.JavaScript("a\u0000b"))))
        }
    }

    @Test
    suspend fun forwardsSelectorAndAsyncScriptOnceEvenWhenTheScriptFails() {
        val calls = mutableListOf<String>()
        val runtime = object : RecordingRuntime() {
            override fun createJob(): RenderJob = object : RenderJob {
                override fun execute(url: String, css: String?, script: String?, timeout: Int): BrowserSnapshot {
                    calls.add("$url $css $script $timeout")
                    throw BrowserFailure("script failed")
                }
                override fun cancel(): Unit = error("No cancellation requested")
                override fun destroy() { calls.add("destroy") }
            }
        }
        val steps = listOf(BrowserStep.WaitFor("p"), BrowserStep.JavaScript("await task()"))
        expectThrows<BrowserFailure> {
            EmbeddedMoli(runtime, Dispatchers.IO).render(BrowserRequest(url, steps, 2.seconds))
        }
        expectThat(calls.toList()).isEqualTo(listOf("$url p (async () => {\nawait task()\n})() 2000", "destroy"))
    }

    @Test
    suspend fun cancellationJoinsNativeCallBeforeDestroy() {
        val started = CompletableDeferred<Unit>()
        val cancelled = CountDownLatch(1)
        val finished = CompletableDeferred<Unit>()
        var destroyed = 0
        val runtime = object : RecordingRuntime() {
            override fun createJob(): RenderJob = object : RenderJob {
                override fun execute(url: String, css: String?, script: String?, timeout: Int): BrowserSnapshot {
                    started.complete(Unit)
                    check(cancelled.await(5, TimeUnit.SECONDS))
                    finished.complete(Unit)
                    return BrowserSnapshot("", url)
                }
                override fun cancel() = cancelled.countDown()
                override fun destroy() {
                    check(finished.isCompleted)
                    destroyed++
                }
            }
        }
        coroutineScope {
            val running = launch { EmbeddedMoli(runtime, Dispatchers.IO).render(BrowserRequest(url)) }
            withTimeout(5.seconds) { started.await() }
            running.cancelAndJoin()
        }
        expectThat(destroyed).isEqualTo(1)
    }

    @Test
    suspend fun cdpTimeoutClosesAndDestroysSessionWithoutRetry() {
        val calls = mutableListOf<String>()
        val runtime = object : RecordingRuntime() {
            override fun openCdp(): CdpTransport = object : CdpTransport {
                override fun send(bytes: ByteArray, timeout: Int) {
                    calls.add("send")
                    checkMoli(MOLI_TIMEOUT, "timed out")
                }
                override fun receive(timeout: Int): ByteArray? = null
                override fun close() { calls.add("close") }
                override fun destroy() { calls.add("destroy") }
            }
        }
        expectThrows<BrowserTimeout> {
            EmbeddedMoli(runtime, Dispatchers.IO).render(BrowserRequest(url, listOf(BrowserStep.Click("button"))))
        }
        expectThat(calls.toList()).isEqualTo(listOf("send", "close", "destroy"))
    }

    private open class RecordingRuntime : MoliRuntime {
        override fun createJob(): RenderJob = error("Unexpected render job")
        override fun openCdp(): CdpTransport = error("Unexpected CDP session")
    }
}
