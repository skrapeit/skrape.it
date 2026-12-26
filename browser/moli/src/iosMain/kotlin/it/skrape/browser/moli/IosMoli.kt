@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.browser.moli

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Navigation
import it.skrape.browser.moli.c.*
import kotlinx.cinterop.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import platform.Foundation.NSTemporaryDirectory

@Suppress("InjectDispatcher")
public actual fun moliBrowser(): BrowserBackend = EmbeddedMoli(IosRuntime, Dispatchers.IO)

private object IosRuntime : MoliRuntime {
    init {
        check(moli_headless_abi_version() == ABI_VERSION.toUInt()) { "Incompatible Moli headless ABI" }
    }

    override fun createJob(): RenderJob = IosRender()
    override fun openCdp(): CdpTransport = IosCdp()
}

private fun MoliHeadlessBytes.copyBytes(): ByteArray {
    if (len > Int.MAX_VALUE.toULong()) throw BrowserFailure("Moli buffer too large")
    return if (len == 0uL) byteArrayOf() else checkNotNull(data).readBytes(len.toInt())
}

private class IosRender : RenderJob {
    private val job = moli_headless_create() ?: throw BrowserFailure("Could not start Moli")

    override fun cancel(): Unit = moli_headless_cancel(job)
    override fun destroy(): Unit = moli_headless_destroy(job)

    override fun execute(url: String, css: String?, script: String?, timeout: Int): BrowserSnapshot = memScoped {
        val request = alloc<MoliHeadlessRequest>()
        request.url = url.cstr.ptr
        request.wait_selector = css?.cstr?.ptr
        request.temporary_root = NSTemporaryDirectory().cstr.ptr
        request.ca_bundle = null
        request.javascript = script?.cstr?.ptr
        request.timeout_ms = timeout.toUInt()
        val code = moli_headless_render(job, request.ptr, sizeOf<MoliHeadlessRequest>().toULong())
        moli_headless_response(job).useContents {
            checkMoli(code, error.copyBytes().decodeToString())
            val finalUrl = final_url.copyBytes().decodeToString()
            if (header_count > Int.MAX_VALUE.toULong()) throw BrowserFailure("Too many response headers")
            val headers = List(header_count.toInt()) { index ->
                moli_headless_header(job, index.toULong()).useContents {
                    name.copyBytes().decodeToString() to value.copyBytes().headerValue()
                }
            }
            val navigation = Navigation(http_status.toInt(), headers = headers, responseUrl = finalUrl)
            BrowserSnapshot(html.copyBytes().decodeToString(), finalUrl, navigation)
        }
    }
}

private class IosCdp : CdpTransport {
    private val session = moli_cdp_create(NSTemporaryDirectory(), null)
        ?: throw BrowserFailure("Could not open Moli CDP")

    override fun send(bytes: ByteArray, timeout: Int): Unit = bytes.usePinned { buffer ->
        val code = moli_cdp_send(session, buffer.addressOf(0).reinterpret(), bytes.size.toULong(), timeout.toUInt())
        checkMoli(code, "CDP send")
    }

    override fun receive(timeout: Int): ByteArray? = memScoped {
        val data = alloc<MoliHeadlessBytes>()
        val code = moli_cdp_receive(session, data.ptr, timeout.toUInt())
        if (code == MOLI_TIMEOUT) return@memScoped null
        checkMoli(code, "CDP receive")
        data.copyBytes()
    }

    override fun close(): Unit = moli_cdp_close(session)
    override fun destroy(): Unit = checkMoli(moli_cdp_destroy(session), "CDP destroy")
}
