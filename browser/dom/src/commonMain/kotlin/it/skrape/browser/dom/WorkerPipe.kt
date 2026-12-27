package it.skrape.browser.dom

import it.skrape.browser.protocol.WorkerWire

/** Blocking byte stream. Implementations must unblock on cancellation or deadline. */
internal interface WorkerPipe {
    fun readFully(bytes: ByteArray)
    fun atEnd(): Boolean
    fun write(bytes: ByteArray)
    fun flush()

    fun writeInt(value: Int) = write(ByteArray(Int.SIZE_BYTES) { index ->
        (value ushr ((Int.SIZE_BYTES - index - 1) * Byte.SIZE_BITS)).toByte()
    })

    fun readInt(): Int = ByteArray(Int.SIZE_BYTES).also(::readFully).fold(0) { result, byte ->
        (result shl Byte.SIZE_BITS) or byte.toUByte().toInt()
    }
}

internal fun WorkerPipe.awaitReady() {
    val expected = WorkerWire.HANDSHAKE.encodeToByteArray()
    val reply = ByteArray(expected.size)
    val ready = readInt() == expected.size && reply.also(::readFully).contentEquals(expected)
    requireBrowser(ready, "Incompatible or unconfined DOM worker")
}

internal interface WorkerChecks {
    fun allowsInline(policy: ContentPolicy, operation: String, payload: String): Boolean
    fun intact(resource: DocumentResponse, integrity: String): Boolean
}

internal interface WorkerCapture {
    val inert: Boolean
    val preview: Boolean
    fun accept(document: RenderedDocument, raw: String)
    fun details(styles: String, data: String)
}

internal class AnimationReply(val result: String, val pending: Boolean)
