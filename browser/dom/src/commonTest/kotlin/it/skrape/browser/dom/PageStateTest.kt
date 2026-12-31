package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.protocol.WorkerWire
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class PageStateTest {
    private val url = "https://shop.invalid/"

    @Test
    fun rejectsAnUnknownWorkerWithoutWritingDocumentBytes() {
        for (handshake in listOf("skrape-dom/0", "skrape-dom/2")) {
            val pipe = Replies(handshake)
            assertFailsWith<BrowserFailure> { pipe.awaitReady() }
            assertEquals(0, pipe.sent)
        }
    }

    @Test
    fun invalidHistoryAndMalformedRepliesFailClosed() = runTest {
        val invalid = listOf(
            Replies("frame", "0", "", "https://other.invalid/", "private", ""),
            Replies("frame", "0", "/next", url, "", ""),
            Replies("frame", "1", "", url, "", ""),
            Replies("resource", "malformed"),
            Replies("tick", "0"),
            Replies("done", "0", "", url, "", ""),
            Replies("frame").apply { writeIntToInput(WorkerWire.URL_BYTES + 1) },
            Replies().apply { writeIntToInput(1); append(byteArrayOf(-1)) },
        )
        for (pipe in invalid) {
            val protocol = WorkerProtocol(pipe, session = true)
            assertFailsWith<BrowserFailure> { PageState(url).snapshot(protocol, "", emptyList()) }
        }
    }

    @Test
    fun successiveBatchesShareTheFrameAndActionLimits() = runTest {
        val fields = List(WorkerWire.FRAMES) { listOf("frame", "1", "", url, "", "") }.flatten()
        val protocol = WorkerProtocol(Replies(*fields.toTypedArray()), session = true)
        val page = PageState(url)
        repeat(WorkerWire.FRAMES) {
            assertFalse(page.finished)
            page.snapshot(protocol, "", page.steps { click("#more") })
        }
        assertTrue(page.finished)
        assertFailsWith<IllegalArgumentException> { page.steps { click("#more") } }
    }

    private class Replies(vararg fields: String) : WorkerPipe {
        private var data = byteArrayOf()
        private var offset = 0
        var sent = 0

        init {
            for (field in fields) {
                val bytes = field.encodeToByteArray()
                writeIntToInput(bytes.size)
                append(bytes)
            }
        }

        fun writeIntToInput(size: Int) = append(ByteArray(4) { (size ushr (24 - it * 8)).toByte() })

        fun append(bytes: ByteArray) {
            data += bytes
        }

        override fun readFully(bytes: ByteArray) {
            data.copyInto(bytes, 0, offset, offset + bytes.size)
            offset += bytes.size
        }

        override fun atEnd(): Boolean = offset == data.size
        override fun write(bytes: ByteArray) {
            sent += bytes.size
        }

        override fun flush() = Unit
    }
}
