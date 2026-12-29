package it.skrape.browser.cdp

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOption
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/** One required output at the end of a browser plan. */
public enum class CaptureFormat(public val capability: String) {
    /** A PNG of the visible viewport at device scale factor 1. */
    PNG("output.png@1"),

    /** A PDF of the document using print styles and A4 paper. */
    PDF("output.pdf@1"),
}

/**
 * The HTML [snapshot] and one [format] from the same render. The caller owns the
 * mutable [bytes]. The library keeps no copy and does not save or upload the output.
 * The HTML and the artifact can contain sensitive data, including form values.
 */
public class BrowserCapture internal constructor(
    public val snapshot: BrowserSnapshot,
    public val format: CaptureFormat,
    public val bytes: ByteArray,
)

private val bloodFormats = setOf(CaptureFormat.PNG, CaptureFormat.PDF)

/** Formats offered by this adapter without starting a browser. Other backends offer none. */
public val BrowserBackend.supportedCaptureFormats: Set<CaptureFormat>
    get() = when {
        this !is CdpBackend -> emptySet()
        isChromium -> setOf(CaptureFormat.PNG, CaptureFormat.PDF)
        else -> bloodFormats.toSet()
    }

/**
 * Run [plan] once and capture [format] after its last step under the same deadline.
 * The desktop viewport defaults to 1280 × 720 CSS pixels. Each side must be in 1..4096
 * and their product at most 4,194,304. [maxBytes] limits the returned file to 1 byte
 * through 8 MiB (default). PDF rejects pages larger than 16,384 × 65,536 CSS pixels.
 *
 * Wait for stable page data in the plan. Capture checks the main document, URL and
 * serialized HTML across the operation. It cannot freeze animations or other live state.
 * No partial result is returned on failure or cancellation. A click may already have run.
 *
 * @throws IllegalArgumentException for invalid limits.
 * @throws UnsupportedBrowserOption for an unsupported format before navigation.
 * @throws BrowserFailure if capture fails, the document changes or the output exceeds a limit.
 * @throws BrowserTimeout if the browser deadline expires.
 */
public suspend fun BrowserBackend.capture(
    plan: BrowserPlan,
    format: CaptureFormat,
    viewportWidth: Int = 1280,
    viewportHeight: Int = 720,
    maxBytes: Int = MAX_BYTES,
): BrowserCapture {
    require(viewportWidth in 1..MAX_SIDE && viewportHeight in 1..MAX_SIDE &&
        viewportWidth * viewportHeight <= MAX_PIXELS) { "Invalid capture viewport" }
    require(maxBytes in 1..MAX_BYTES) { "Invalid capture byte limit" }
    if (this !is CdpBackend || format !in supportedCaptureFormats) {
        throw UnsupportedBrowserOption("Backend", "${format.capability} at step ${plan.operations.size + 1}")
    }
    val capture = Capture(format, viewportWidth, viewportHeight, maxBytes)
    val snapshot = captureSnapshot(plan, capture)
    return BrowserCapture(snapshot, format, capture.bytes)
}

// Never propagate protocol or page exceptions that can include URLs, form input or the page itself.
@Suppress("SwallowedException")
private suspend fun CdpBackend.captureSnapshot(plan: BrowserPlan, capture: Capture): BrowserSnapshot = try {
    renderWith(plan, capture)
} catch (failure: CaptureError) {
    throw BrowserFailure("CDP capture: ${failure.reason}")
} catch (_: BrowserFailure) {
    throw BrowserFailure("CDP capture failed")
}

private const val MAX_SIDE = 4096
private const val MAX_PIXELS = 4 * 1024 * 1024
private const val MAX_BYTES = 8 * 1024 * 1024

internal class CaptureError(val reason: String) : Exception(reason)

internal fun rejectCapture(reason: String): Nothing = throw CaptureError(reason)

private class Capture(
    private val format: CaptureFormat,
    private val width: Int,
    private val height: Int,
    private val limit: Int,
) : CdpExtension {
    override val supportsBlood: Boolean get() = format in bloodFormats
    private lateinit var loader: String
    private lateinit var before: JsonObject
    lateinit var bytes: ByteArray
        private set

    override fun beforeNavigation(page: CdpPage) {
        page.command("Emulation.setDeviceMetricsOverride", buildJsonObject {
            put("width", width)
            put("height", height)
            put("deviceScaleFactor", 1)
            put("mobile", false)
        })
    }

    override fun afterActions(page: CdpPage, navigation: CdpNavigation) {
        loader = page.mainFrame().text("loaderId") ?: rejectCapture("missing document")
        before = page.evaluate(SNAPSHOT_SCRIPT).jsonObject
        if (navigation.loading) rejectCapture("pending navigation")
        bytes = when (format) {
            CaptureFormat.PNG -> page.screenshot(width, height, limit)
            CaptureFormat.PDF -> page.printDocument(limit)
        }
    }

    override fun afterSnapshot(page: CdpPage, navigation: CdpNavigation, snapshot: BrowserSnapshot) {
        val moved = loader != page.mainFrame().text("loaderId") || navigation.loading
        if (moved || before.text("url") != snapshot.url || before.text("html") != snapshot.html) {
            rejectCapture("document changed")
        }
    }
}
