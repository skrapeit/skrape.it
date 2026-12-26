package it.skrape.browser.moli

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Navigation
import kotlinx.coroutines.Dispatchers

@Suppress("InjectDispatcher")
public actual fun moliBrowser(): BrowserBackend = EmbeddedMoli(AndroidRuntime, Dispatchers.IO)

private object AndroidRuntime : MoliRuntime {
    override fun createJob(): RenderJob = AndroidRender()
    override fun openCdp(): CdpTransport = AndroidCdp()
}

private fun String.cString(): ByteArray = (this + '\u0000').encodeToByteArray()

// Android sets java.io.tmpdir to the application's private cache directory.
private fun temporaryRoot(): ByteArray = checkNotNull(System.getProperty("java.io.tmpdir")).cString()

private class AndroidRender : RenderJob {
    private val job = MoliJni.create().also { if (it == 0L) throw BrowserFailure("Could not start Moli") }

    override fun cancel(): Unit = MoliJni.cancel(job)
    override fun destroy(): Unit = MoliJni.destroy(job)

    override fun execute(url: String, css: String?, script: String?, timeout: Int): BrowserSnapshot {
        val code = MoliJni.render(job, url.cString(), css?.cString(), temporaryRoot(), script?.cString(), timeout)
        val data = MoliJni.response(job) ?: throw BrowserFailure("Invalid Moli response")
        checkMoli(code, data[ERROR].decodeToString())
        val finalUrl = data[FINAL_URL].decodeToString()
        val status = data[STATUS][0].toUByte().toInt() + (data[STATUS][1].toUByte().toInt() shl Byte.SIZE_BITS)
        val headers = (FIRST_HEADER until data.size step 2).map {
            data[it].decodeToString() to data[it + 1].headerValue()
        }
        val navigation = Navigation(status, headers = headers, responseUrl = finalUrl)
        return BrowserSnapshot(data[HTML].decodeToString(), finalUrl, navigation)
    }
}

// Matches the copied fields in moli.c. Raw response pointers never cross the JNI boundary.
private const val HTML = 0
private const val FINAL_URL = 1
private const val ERROR = 2
private const val STATUS = 3
private const val FIRST_HEADER = 4

private class AndroidCdp : CdpTransport {
    private val session = MoliJni.openCdp(temporaryRoot()).also {
        if (it == 0L) throw BrowserFailure("Could not open Moli CDP")
    }

    override fun send(bytes: ByteArray, timeout: Int): Unit =
        checkMoli(MoliJni.send(session, bytes, timeout), "CDP send")

    override fun receive(timeout: Int): ByteArray? = try {
        MoliJni.receive(session, timeout)
    } catch (failure: IllegalStateException) {
        throw BrowserFailure("Moli CDP receive failed", failure)
    }

    override fun close(): Unit = MoliJni.closeCdp(session)
    override fun destroy(): Unit = checkMoli(MoliJni.destroyCdp(session), "CDP destroy")
}

private object MoliJni {
    init {
        // Load Moli explicitly so JNI_OnLoad can discover the Android trust anchors.
        System.loadLibrary("moli_headless")
        System.loadLibrary("skrapeit_moli")
        check(version() == ABI_VERSION) { "Incompatible Moli headless ABI" }
    }

    private external fun version(): Int
    external fun create(): Long
    // Keep the JNI arguments typed and in sync with the C bridge.
    @Suppress("LongParameterList")
    external fun render(
        job: Long,
        url: ByteArray,
        css: ByteArray?,
        root: ByteArray,
        script: ByteArray?,
        timeout: Int,
    ): Int
    external fun response(job: Long): Array<ByteArray>?
    external fun cancel(job: Long)
    external fun destroy(job: Long)
    external fun openCdp(root: ByteArray): Long
    external fun send(session: Long, bytes: ByteArray, timeout: Int): Int
    external fun receive(session: Long, timeout: Int): ByteArray?
    external fun closeCdp(session: Long)
    external fun destroyCdp(session: Long): Int
}
