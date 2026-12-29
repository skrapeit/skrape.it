package it.skrape.browser.cdp

import it.skrape.browser.BrowserTimeout
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TestTimeSource
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo

class CdpDeadlineTest {
    @Test
    fun sendsOneCompleteFrameWhenTimeRemains() {
        val browser = RecordingProcess {}
        val deadline = Deadline(5_000, "Test browser", TestTimeSource())
        CdpConnection(browser, deadline, "Test browser").use { connection ->
            expectThat(connection.send("Page.enable", null, null)).isEqualTo(1)
            expectThat(browser.commands.toByteArray().decodeToString())
                .isEqualTo("""{"id":1,"method":"Page.enable"}""" + '\u0000')
        }
    }

    @Test
    fun refusesAnExpiredActionBeforeOpeningThePipe() {
        val deadline = Deadline(0, "Test browser")
        val browser = RecordingProcess { error("Opened the pipe for an expired action") }
        CdpConnection(browser, deadline, "Test browser").use { connection ->
            expectThrows<BrowserTimeout> { connection.send("Input.dispatchMouseEvent", null, null) }
            expectThat(browser.commands.size()).isEqualTo(0)
        }
    }

    @Test
    fun neverWritesAnActionWhenTheDeadlineExpiresBeforeThePipeIsReady() {
        val clock = TestTimeSource()
        val deadline = Deadline(5_000, "Test browser", clock)
        val browser = RecordingProcess { clock += 5.seconds }
        CdpConnection(browser, deadline, "Test browser").use { connection ->
            expectThrows<BrowserTimeout> { connection.send("Input.dispatchMouseEvent", null, null) }
            expectThat(browser.commands.size()).isEqualTo(0)
        }
    }

    private class RecordingProcess(private val beforeWrite: () -> Unit) : Process() {
        val commands = ByteArrayOutputStream()

        override fun getOutputStream(): OutputStream = commands.also { beforeWrite() }
        override fun getInputStream(): InputStream = InputStream.nullInputStream()
        override fun getErrorStream(): InputStream = InputStream.nullInputStream()
        override fun waitFor(): Int = 0
        override fun exitValue(): Int = 0
        override fun destroy() = Unit
    }
}
