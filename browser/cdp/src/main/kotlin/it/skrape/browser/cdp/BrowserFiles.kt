package it.skrape.browser.cdp

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCondition
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserOperation
import it.skrape.browser.BrowserPlan
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOperation
import java.net.URI
import java.net.URISyntaxException
import kotlin.time.Duration.Companion.seconds

private const val MAX_BYTES = 4 shl 20
private const val DEFAULT_BYTES = 1 shl 20
private const val MAX_FILES = 4
private const val MAX_SELECTOR = 1024
private const val MAX_OPERATIONS = 64
private val maxDuration = 60.seconds
private val fileName = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,95}")
private val device = Regex("CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9]")

private fun validateName(name: String) {
    require(fileName.matches(name) && !name.endsWith('.') && !device.matches(name.substringBefore('.').uppercase())) {
        "Invalid browser file name"
    }
}

private fun validateSelector(selector: String) {
    require(selector.isNotBlank() && selector.length <= MAX_SELECTOR) { "Invalid file operation selector" }
}

/**
 * A named, in-memory file. Copies [bytes] on input and on every read. No name is interpreted as a path.
 * [name] starts with an ASCII letter or digit and contains at most 96 ASCII letters, digits, dots,
 * hyphens or underscores. Trailing dots and reserved device names are invalid.
 * @throws IllegalArgumentException for an invalid name or more than 4 MiB.
 */
public class BrowserFile(public val name: String, bytes: ByteArray) {
    init {
        validateName(name)
        require(bytes.size <= MAX_BYTES) { "Browser file exceeds the byte limit" }
    }

    private val content = bytes.copyOf()
    internal val size: Int get() = content.size
    public val bytes: ByteArray get() = content.copyOf()
}

/**
 * Supply one to four [files] to a top-level file input at [selector]. Once assigned, page scripts
 * can read all their contents. Only use this with trusted pages and approved data.
 * @throws IllegalArgumentException for an invalid selector length, duplicate names ignoring case,
 * invalid count or more than 4 MiB in total.
 */
public class BrowserUpload(public val selector: String, files: List<BrowserFile>) {
    public val files: List<BrowserFile> = buildList {
        validateSelector(selector)
        for (file in files) {
            require(size < MAX_FILES) { "Too many browser files" }
            require(none { it.name.equals(file.name, ignoreCase = true) }) { "Duplicate browser file name" }
            add(file)
        }
        require(isNotEmpty() && sumOf { it.size } <= MAX_BYTES) { "Expected 1 to 4 files within the byte limit" }
    }
}

/**
 * Receive a single attachment in memory from the exact absolute [url] under the caller's [name].
 * [maxBytes] defaults to 1 MiB. No server filename is used.
 * @throws IllegalArgumentException for an invalid HTTP(S) URL, invalid [BrowserFile] name or
 * a limit outside 1 byte to 4 MiB.
 */
public class DownloadTarget(public val url: String, public val name: String, public val maxBytes: Int = DEFAULT_BYTES) {
    internal val origin: String = origin(url)

    init {
        validateName(name)
        require(maxBytes in 1..MAX_BYTES) { "Invalid download limit" }
    }
}

/** The active document after the click and exactly one complete in-memory attachment. */
public class BrowserReceipt internal constructor(public val snapshot: BrowserSnapshot, public val file: BrowserFile)

/** Exact file operation identifiers accepted by [download]. Only local direct Chromium opts in. */
public val BrowserBackend.supportedFileOperations: Set<String>
    get() = if (this is CdpBackend && isChromium) setOf("input.files@1", "output.attachment@1") else emptySet()

/**
 * Run [plan] once and click [click] to collect one attachment from the same-origin [target].
 * Expect a GET, or supply [upload] for a multipart POST. Only waits and fills may precede the
 * transfer. Use a trusted page and browser. Scripts can access all supplied bytes.
 *
 * No upload or download path is opened. Require a 200 attachment with a known positive length
 * within the target limit. A failure returns no partial file. A submission may already have succeeded. Never retry
 * without checking with the receiving service.
 *
 * @throws IllegalArgumentException for incompatible URLs, limits, options or selector lengths.
 * @throws UnsupportedBrowserOperation before rendering on other backends or for unsupported steps.
 * @throws BrowserFailure if the browser, click or transfer fails.
 * @throws BrowserTimeout if the shared request deadline (at most 60 seconds) expires.
 */
public suspend fun BrowserBackend.download(
    plan: BrowserPlan,
    click: String,
    target: DownloadTarget,
    upload: BrowserUpload? = null,
): BrowserReceipt {
    if (this !is CdpBackend || !isChromium) throw UnsupportedBrowserOperation(plan.operations.size)
    validateSelector(click)
    plan.validateTransfer(target, upload != null)
    val transfer = CdpTransfer(click, target, upload)
    val snapshot = try {
        renderWith(plan, transfer)
    } catch (_: BrowserFailure) {
        // The page can include uploaded data in a JavaScript error or CDP response.
        throw BrowserFailure("Chromium file transfer failed")
    }
    return BrowserReceipt(snapshot, transfer.file)
}

private fun BrowserPlan.validateTransfer(target: DownloadTarget, uploading: Boolean) {
    (val url, val timeout, val proxyConfig, val proxyProfile, val headers) = request
    require(headers.isEmpty() && proxyConfig == null && proxyProfile == null) {
        "File transfers cannot use headers or proxies"
    }
    require(timeout <= maxDuration) { "File transfer deadline exceeds 60 seconds" }
    require(origin(url) == target.origin) { "Expected a same-origin download URL" }
    val extra = if (uploading) 2 else 1
    require(operations.size + extra <= MAX_OPERATIONS) { "Too many browser operations" }
    operations.forEachIndexed { index, operation ->
        val allowed = when (operation) {
            is BrowserCondition -> true
            is BrowserOperation.Action -> operation.step is BrowserStep.WaitFor || operation.step is BrowserStep.Fill
            else -> false
        }
        if (!allowed) throw UnsupportedBrowserOperation(index, operation)
    }
}

private fun origin(url: String): String {
    val uri = try {
        URI(url)
    } catch (_: URISyntaxException) {
        throw IllegalArgumentException("Invalid file transfer URL")
    }
    require(uri.scheme in setOf("http", "https") && uri.host != null && uri.userInfo == null && uri.fragment == null) {
        "Expected an HTTP(S) URL without credentials or fragment"
    }
    return uri.scheme + "://" + uri.rawAuthority
}
