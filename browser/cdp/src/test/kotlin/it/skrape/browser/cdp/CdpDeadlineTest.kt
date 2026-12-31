package it.skrape.browser.cdp

import it.skrape.browser.BrowserTimeout
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.Executors
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class CdpDeadlineTest {
    @Test
    fun sendsOneCompleteFrameWhenTimeRemains() {
        val browser = RecordingProcess()
        val deadline = Deadline(5_000, "Test browser")
        CdpConnection(browser, deadline, "Test browser").use { connection ->
            expectThat(connection.send("Page.enable", null, null)).isEqualTo(1)
            expectThat(browser.commands.toByteArray().decodeToString())
                .isEqualTo("""{"id":1,"method":"Page.enable"}""" + '\u0000')
        }
    }

    @Test
    fun refusesAnExpiredActionBeforeSubmittingToTheWriter() {
        val deadline = Deadline(0, "Test browser")
        val browser = RecordingProcess()
        val writer = Executors.newSingleThreadExecutor { error("Submitted an expired command") }
        CdpConnection(browser, deadline, "Test browser", writer).use { connection ->
            expectThrows<BrowserTimeout> { connection.send("Input.dispatchMouseEvent", null, null) }
            expectThat(browser.commands.size()).isEqualTo(0)
        }
    }

    @Test
    fun neverWritesAnActionWhenTheDeadlineExpiresBeforeThePipeIsReady() {
        val start = WriterMark()
        val deadline = Deadline(5_000, "Test browser", start)
        val browser = RecordingProcess { start.expire() }
        CdpConnection(browser, deadline, "Test browser").use { connection ->
            expectThrows<BrowserTimeout> { connection.send("Input.dispatchMouseEvent", null, null) }
            expectThat(browser.commands.size()).isEqualTo(0)
        }
    }

    @Test
    fun doesNotTerminateAnExpiredFrameAfterWritingItsPayload() {
        val start = WriterMark()
        val deadline = Deadline(5_000, "Test browser", start)
        val pipe = object : ByteArrayOutputStream() {
            override fun write(bytes: ByteArray) {
                super.write(bytes)
                start.expire()
            }
        }
        CdpConnection(RecordingProcess(pipe), deadline, "Test browser").use { connection ->
            expectThrows<BrowserTimeout> { connection.send("Input.dispatchMouseEvent", null, null) }
            expectThat(pipe.toByteArray().decodeToString())
                .isEqualTo("""{"id":1,"method":"Input.dispatchMouseEvent"}""")
        }
    }

    // Keep the caller waiting for the writer's result, so the timeout must come from the writer.
    private class WriterMark : TimeMark {
        private val caller = Thread.currentThread()
        private var elapsed = Duration.ZERO

        fun expire() {
            elapsed = 5.seconds
        }

        override fun elapsedNow(): Duration = if (Thread.currentThread() === caller) Duration.ZERO else elapsed
    }

    private class RecordingProcess(
        val commands: ByteArrayOutputStream = ByteArrayOutputStream(),
        private val beforeWrite: () -> Unit = {},
    ) : Process() {
        override fun getOutputStream(): OutputStream = commands.also { beforeWrite() }
        override fun getInputStream(): InputStream = InputStream.nullInputStream()
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int = 0
        override fun exitValue(): Int = 0
        override fun destroy() = Unit
    }
}
