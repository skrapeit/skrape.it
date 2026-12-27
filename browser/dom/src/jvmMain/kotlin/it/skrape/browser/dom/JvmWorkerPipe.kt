package it.skrape.browser.dom

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

internal fun jvmProtocol(
    input: InputStream,
    output: OutputStream,
    session: Boolean = false,
    animationRead: String? = null,
): WorkerProtocol = WorkerProtocol(JvmWorkerPipe(input, output), session, animationRead, JvmChecks)

private class JvmWorkerPipe(input: InputStream, output: OutputStream) : WorkerPipe {
    private val source = DataInputStream(input.buffered())
    private val sink = DataOutputStream(output.buffered())

    override fun readFully(bytes: ByteArray) = source.readFully(bytes)
    override fun readInt(): Int = source.readInt()
    override fun atEnd(): Boolean = source.read() == -1
    override fun writeInt(value: Int) = sink.writeInt(value)
    override fun write(bytes: ByteArray) = sink.write(bytes)
    override fun flush() = sink.flush()
}

private object JvmChecks : WorkerChecks {
    override fun allowsInline(policy: ContentPolicy, operation: String, payload: String): Boolean =
        policy.allowsInlineSource(operation, payload)

    override fun intact(resource: DocumentResponse, integrity: String): Boolean = resource.intact(integrity)
}
