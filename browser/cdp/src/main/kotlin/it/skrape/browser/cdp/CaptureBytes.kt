package it.skrape.browser.cdp

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlin.io.encoding.Base64
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

private const val PNG_HEADER = 0x89504E470D0A1A0AuL
private const val MIN_PNG_BYTES = 45 // Signature, IHDR and IEND
private const val TYPE_OFFSET = 12
private const val WIDTH_OFFSET = 16
private const val HEIGHT_OFFSET = 20
private const val PDF_SUFFIX_BYTES = 16
private const val PDF_HEADER = "%PDF-"
private const val A4_WIDTH_MM = 210
private const val A4_HEIGHT_MM = 297
private const val PNG_END = 0x49454E44AE426082L
private const val PNG_IHDR = 0x49484452
private const val MAX_PAGE_WIDTH = 16_384.0
private const val MAX_PAGE_HEIGHT = 65_536.0
private const val CHUNK_BYTES = 64 * 1024
private const val MILLIMETERS_PER_INCH = 25.4

internal fun CdpPage.screenshot(width: Int, height: Int, limit: Int): ByteArray {
    val response = command("Page.captureScreenshot", buildJsonObject {
        put("format", "png")
        put("fromSurface", true)
        put("captureBeyondViewport", false)
    })
    val bytes = response.payload(limit)
    val frame = ByteBuffer.wrap(bytes)
    if (bytes.size < MIN_PNG_BYTES || frame.long.toULong() != PNG_HEADER || frame.getInt(TYPE_OFFSET) != PNG_IHDR) {
        rejectCapture("invalid PNG header")
    }
    if (frame.getInt(WIDTH_OFFSET) != width || frame.getInt(HEIGHT_OFFSET) != height) {
        rejectCapture("unexpected viewport")
    }
    if (frame.getLong(bytes.size - Long.SIZE_BYTES) != PNG_END) rejectCapture("incomplete PNG")
    return bytes
}

internal fun CdpPage.printDocument(limit: Int): ByteArray {
    val bounds = command("Page.getLayoutMetrics")["cssContentSize"]?.jsonObject
        ?: rejectCapture("missing page bounds")
    if (!bounds.fits("width", MAX_PAGE_WIDTH) || !bounds.fits("height", MAX_PAGE_HEIGHT)) {
        rejectCapture("page size limit exceeded")
    }
    val stream = command("Page.printToPDF", buildJsonObject {
        put("transferMode", "ReturnAsStream")
        put("paperWidth", A4_WIDTH_MM / MILLIMETERS_PER_INCH)
        put("paperHeight", A4_HEIGHT_MM / MILLIMETERS_PER_INCH)
        put("displayHeaderFooter", false)
        put("printBackground", true)
    }).text("stream") ?: rejectCapture("missing PDF stream")
    val handle = buildJsonObject { put("handle", stream) }
    val bytes = readPdf(limit) { size ->
        command("IO.read", buildJsonObject {
            put("handle", stream)
            put("size", size)
        })
    }
    // On failure or cancellation the render terminates the dedicated process and its streams.
    command("IO.close", handle)
    return bytes
}

private fun JsonObject.fits(name: String, maximum: Double): Boolean =
    this[name]?.jsonPrimitive?.doubleOrNull?.let { it in 0.0..maximum } == true

internal fun readPdf(limit: Int, read: (Int) -> JsonObject): ByteArray {
    val output = ByteArrayOutputStream(minOf(limit, CHUNK_BYTES))
    do {
        // The extra byte distinguishes an exact fit from a truncated stream.
        val remaining = limit - output.size()
        val response = read(minOf(CHUNK_BYTES, remaining + 1))
        val end = response["eof"]?.jsonPrimitive?.booleanOrNull ?: rejectCapture("invalid PDF stream")
        val bytes = response.payload(remaining)
        if (bytes.isNotEmpty() && response["base64Encoded"]?.jsonPrimitive?.booleanOrNull != true) {
            rejectCapture("invalid PDF encoding")
        }
        if (bytes.isEmpty() && !end) rejectCapture("empty PDF chunk")
        output.write(bytes)
    } while (!end)
    val pdf = output.toByteArray()
    if (pdf.size < PDF_SUFFIX_BYTES || pdf.decodeToString(0, PDF_HEADER.length) != PDF_HEADER ||
        !pdf.decodeToString(pdf.size - PDF_SUFFIX_BYTES).trimEnd().endsWith("%%EOF")
    ) {
        rejectCapture("incomplete PDF")
    }
    return pdf
}

// A padded base64 group has four characters for up to three bytes.
private const val GROUP_CHARACTERS = 4
private const val GROUP_BYTES = 3

private fun JsonObject.payload(limit: Int): ByteArray {
    val encoded = text("data") ?: rejectCapture("missing payload")
    val groups = (limit + GROUP_BYTES - 1) / GROUP_BYTES
    if (encoded.length > groups * GROUP_CHARACTERS) rejectCapture("byte limit exceeded")
    val decoded = try {
        Base64.decode(encoded)
    } catch (_: IllegalArgumentException) {
        rejectCapture("invalid payload")
    }
    if (decoded.size > limit) rejectCapture("byte limit exceeded")
    return decoded
}
