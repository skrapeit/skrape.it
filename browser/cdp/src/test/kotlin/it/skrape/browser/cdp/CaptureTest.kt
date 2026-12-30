package it.skrape.browser.cdp

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.UnsupportedBrowserOption
import it.skrape.browser.plan
import java.nio.file.Path
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isNotNull
import strikt.assertions.message

class CaptureTest {
    private val checkout = BrowserRequest("https://shop.test/").plan { click("#submit") }
    private val chromium = CdpBackend(Path.of("never-start"))

    @Test
    fun refusesUnsupportedOutputsBeforeAnyClick() {
        var renders = 0
        val legacy = BrowserBackend { renders++; error("Unexpected navigation") }
        expectThat(legacy.supportedCaptureFormats).isEqualTo(emptySet())
        for (format in CaptureFormat.entries) {
            expectThrows<UnsupportedBrowserOption> { legacy.capture(checkout, format) }
                .message.isNotNull().contains("step 2")
        }
        expectThat(renders).isEqualTo(0)
    }

    @Test
    fun boundsTheViewportAndRetainedBytesBeforeStartingTheBrowser() {
        expectThat(chromium.supportedCaptureFormats).isEqualTo(setOf(CaptureFormat.PNG, CaptureFormat.PDF))
        expectThrows<IllegalArgumentException> { chromium.capture(checkout, CaptureFormat.PNG, viewportWidth = 0) }
            .message.isNotNull().contains("viewport")
        expectThrows<IllegalArgumentException> {
            chromium.capture(checkout, CaptureFormat.PNG, viewportWidth = 4096, viewportHeight = 4096)
        }.message.isNotNull().contains("viewport")
        expectThrows<IllegalArgumentException> { chromium.capture(checkout, CaptureFormat.PDF, maxBytes = 0) }
            .message.isNotNull().contains("byte")
        expectThrows<IllegalArgumentException> {
            chromium.capture(checkout, CaptureFormat.PNG, maxBytes = Int.MAX_VALUE)
        }.message.isNotNull().contains("byte")
    }

    @Test
    fun acceptsMultipleChunksAtTheExactLimitIncludingAnEmptyFinalRead() {
        val chunks = listOf("%PDF-1.7\n", "page\n%%EOF\n", "")
        val file = chunks.joinToString("")
        val reads = mutableListOf<Int>()
        val result = readPdf(file.length) { size ->
            reads += size
            chunk(chunks[reads.lastIndex], end = reads.size == chunks.size)
        }
        expectThat(reads.toList()).isEqualTo(listOf(file.length + 1, chunks[1].length + 1, 1))
        expectThat(result.decodeToString()).isEqualTo(file)
    }

    @Test
    fun refusesIncompleteStalledOrOversizedStreamsWithoutRevealingTheirContents() {
        val file = listOf("%PDF-1.7", "private", "%%EOF", "").joinToString("\n")
        expectThrows<CaptureError> { readPdf(file.length - 1) { chunk(file) } }
            .message.isNotNull().isEqualTo("byte limit exceeded")
        expectThrows<CaptureError> { readPdf(1024) { chunk("") } }
        expectThrows<CaptureError> { readPdf(1024) { chunk("", end = false) } }
        expectThrows<CaptureError> { readPdf(1024) { chunk(file.substringBefore("%%EOF")) } }
        expectThrows<CaptureError> { readPdf(1024) { chunk(file, binary = false) } }
        expectThrows<CaptureError> { readPdf(1024) { chunk(file, encoded = "private!") } }
            .message.isNotNull().isEqualTo("invalid payload")
    }

    private fun chunk(
        text: String,
        end: Boolean = true,
        binary: Boolean = true,
        encoded: String = Base64.encode(text.encodeToByteArray()),
    ) = buildJsonObject {
        put("base64Encoded", binary)
        put("data", encoded)
        put("eof", end)
    }
}
