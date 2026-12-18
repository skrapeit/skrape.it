package it.skrape.browser.scripted

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserStep
import kotlinx.coroutines.test.runTest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import kotlin.test.*

class WorkerProtocolTest {
    private val offline = object : DocumentServices {
        override suspend fun resource(url: String): String? = null
        override fun cookies(): String = ""
        override fun setCookie(value: String) = error("Unexpected cookie")
    }

    private fun frames(vararg fields: String): ByteArray = ByteArrayOutputStream().also { bytes ->
        DataOutputStream(bytes).use { output ->
            fields.forEach { field ->
                val data = field.encodeToByteArray()
                output.writeInt(data.size)
                output.write(data)
            }
        }
    }.toByteArray()

    private suspend fun exchange(data: ByteArray, steps: List<BrowserStep> = emptyList()): RenderedDocument =
        WorkerProtocol(ByteArrayInputStream(data), ByteArrayOutputStream())
            .exchange("https://example.test/", "", steps, offline)

    @Test
    fun rejectsInvalidLengthsBeforeAllocating() = runTest {
        assertFailsWith<BrowserFailure> { exchange(byteArrayOf(-1, -1, -1, -1)) }
        assertFailsWith<BrowserFailure> { exchange(byteArrayOf(127, -1, -1, -1)) }
    }

    @Test
    fun rejectsUnknownOperationsAndTrailingMessages() = runTest {
        assertFailsWith<BrowserFailure> { exchange(frames("unknown", "value")) }
        val completed = frames("done", "0", "", "https://example.test/", "🦊", "")
        assertEquals("🦊", exchange(completed).html)
        assertFailsWith<BrowserFailure> { exchange(completed + frames("get", "late")) }
    }

    @Test
    fun checksConsumedActionCount() = runTest {
        val actions = listOf(BrowserStep.Click("a"), BrowserStep.WaitFor("body"))
        fun result(count: String, destination: String) =
            frames("done", count, destination, "https://example.test/", "", "a\nb")
        assertFailsWith<BrowserFailure> { exchange(result("1", ""), actions) }
        assertFailsWith<BrowserFailure> { exchange(result("3", "next"), actions) }
        val reply = exchange(result("1", "next"), actions)
        assertEquals(1, reply.navigation?.completedSteps)
        assertEquals(listOf("a", "b"), reply.scriptErrors)
    }

    @Test
    fun refusesUnsupportedTargets() {
        assertEquals("linuxX64", BundledWorker.platform("Linux", "amd64"))
        assertEquals("linuxArm64", BundledWorker.platform("Linux", "aarch64"))
        assertEquals("macosArm64", BundledWorker.platform("Mac OS X", "arm64"))
        assertFailsWith<BrowserFailure> { BundledWorker.platform("Mac OS X", "x86_64") }
        assertFailsWith<BrowserFailure> { BundledWorker.platform("Windows 11", "amd64") }
    }
}
