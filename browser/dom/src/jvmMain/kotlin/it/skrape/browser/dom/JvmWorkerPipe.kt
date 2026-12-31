package it.skrape.browser.dom

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest

internal fun jvmProtocol(
    input: InputStream,
    output: OutputStream,
    session: Boolean = false,
    animationRead: String? = null,
    timings: WorkerTimings? = null,
): WorkerProtocol {
    val pipe = JvmWorkerPipe(input, output)
    if (timings == null) return WorkerProtocol(pipe, session, animationRead, jvmChecks)
    check(!session && animationRead == null)
    pipe.awaitReady()
    return WorkerProtocol(pipe, checks = jvmChecks, timing = timings::record)
}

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

private val jvmChecks = WorkerChecks { algorithm, bytes ->
    MessageDigest.getInstance("SHA-" + algorithm.drop(3)).digest(bytes)
}
