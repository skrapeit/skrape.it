package it.skrape.script.host

import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.internal.parser.Parser
import it.skrape.script.port.Resource
import it.skrape.script.runtime.*
import kotlin.system.exitProcess

private fun number(limit: Int): Int {
    val n = readBytes(4).fold(0) { sum, byte -> (sum shl 8) or (byte.toInt() and 255) }
    require(n in 0..limit)
    return n
}

private fun field(limit: Int) = readBytes(number(limit)).decodeToString(throwOnInvalidSequence = true)

private fun address() = validatedAddress(field(WorkerWire.URL_BYTES))

private fun reply(fields: List<String>) {
    val data = fields.map { it.encodeToByteArray() }
    require(data.sumOf { it.size + 4 } <= WorkerWire.DOCUMENT_BYTES)
    for (bytes in data) {
        sendBytes(ByteArray(4) { (bytes.size ushr (24 - it * 8)).toByte() })
        sendBytes(bytes)
    }
}

// Parent owns all I/O. Only bounded requests can cross the pipe, never a socket.
private class ParentSession(override val policy: String?, private val profile: WorkerProfile?) : ResourceLoader {
    private var bytesLeft = WorkerWire.RESOURCE_BYTES
    private var messages = WorkerWire.REQUESTS

    fun exchange(kind: String, payload: String): String =
        receive(kind, payload).decodeToString(throwOnInvalidSequence = true)

    private fun receive(kind: String, payload: String): ByteArray {
        require(--messages >= 0 && payload.length <= WorkerWire.DOCUMENT_BYTES)
        return profile.during(WorkerStage.PARENT) {
            reply(listOf(kind, payload))
            val header = if (kind == "resource") WorkerWire.FETCH_HEADER_BYTES else 0
            val size = number(minOf(bytesLeft, WorkerWire.DOCUMENT_BYTES + 1 + header))
            bytesLeft -= size
            readBytes(size)
        }
    }

    override fun get(absoluteUrl: String, request: ResourceRequest): Resource? {
        val payload = request.encode(absoluteUrl)
        if (payload.encodeToByteArray().size > WorkerWire.REQUEST_BYTES) return null
        val frame = receive("resource", payload)
        return when (frame.firstOrNull()?.toInt()?.toChar()) {
            null -> null
            WorkerWire.TEXT -> Resource.Text(frame.decodeToString(startIndex = 1, throwOnInvalidSequence = true))
            WorkerWire.REDIRECTED_MODULE -> {
                require(request.destination == Destination.MODULE)
                val end = frame.indexOf('\n'.code.toByte())
                require(end in 2..WorkerWire.URL_BYTES + 1)
                val url = frame.decodeToString(1, end, throwOnInvalidSequence = true)
                val source = frame.decodeToString(startIndex = end + 1, throwOnInvalidSequence = true)
                Resource.Text(source, validatedAddress(url))
            }
            WorkerWire.WASM, WorkerWire.BINARY -> Resource.Binary(frame)
            else -> error("Unknown resource type")
        }
    }
}

private fun render(workerMode: WorkerMode, profile: WorkerProfile?): List<String> {
    // The host sends the URL only after stopping its launch timer.
    val url = address()
    val engine = profile.during(WorkerStage.INIT) { QuickJs(extended = workerMode.extended) }
    val html = field(WorkerWire.DOCUMENT_BYTES)
    val first = number(WorkerWire.POLICY)
    val policy = if (first == WorkerWire.POLICY) field(WorkerWire.FLAGS_BYTES) else null
    val mode = if (policy == null) first else number(WorkerWire.ANIMATED)
    if (mode == WorkerWire.INERT) {
        val document = profile.during(WorkerStage.PARSE) { Parser.parse(html, url) }
        return profile.during(WorkerStage.SERIALIZE) {
            val layout = DocumentStyles(document, emptyMap()).layout(document)
            listOf("done", "0", "", url, html, "", layout)
        }
    }
    val session = ParentSession(policy, profile)
    var remaining = WorkerWire.ACTIONS
    fun actions(count: Int): List<String> {
        remaining -= count
        require(remaining >= 0)
        return List(count) { field(WorkerWire.SCRIPT_BYTES) }
    }
    if (mode != WorkerWire.SESSION && mode != WorkerWire.ANIMATED) {
        val preview = mode == WorkerWire.PREVIEW
        val steps = actions(if (preview) number(remaining) else mode)
        return renderPage(
            url, html, steps, engine, session, session::exchange,
            inspection = { if (preview) mode else 0 }, profile = profile,
        )
    }
    require(profile == null) { "Profiling requires a single document" }
    // A client owns one document. Keep the same host, quotas and JS realm between frames.
    var frames = WorkerWire.FRAMES
    val read = if (mode == WorkerWire.ANIMATED) field(WorkerWire.SCRIPT_BYTES) else null
    var ticks = WorkerWire.TICKS
    var inspection = 0
    fun batch(tick: ((Int) -> String)? = null): List<String> {
        var marker = number(WorkerWire.TICK)
        while (marker == WorkerWire.TICK) {
            require(tick != null && read != null && ticks-- > 0)
            val result = tick(number(WorkerWire.ELAPSED_MS))
            require(result.encodeToByteArray().size <= WorkerWire.TICK_BYTES)
            reply(listOf("tick", result))
            marker = number(WorkerWire.TICK)
        }
        inspection = if (marker == WorkerWire.INSPECT || marker == WorkerWire.PREVIEW) marker else 0
        return actions(if (inspection != 0) number(remaining) else marker)
    }
    return renderPage(url, html, batch(), engine, session, session::exchange, { inspection }, read) { frame, tick ->
        require(frames-- > 0)
        reply(frame)
        batch(tick)
    }
}

internal enum class WorkerMode(val extended: Boolean = false, val profiled: Boolean = false) {
    STANDARD, EXTENDED(extended = true), SESSION, PROFILED(profiled = true),
    EXTENDED_PROFILED(extended = true, profiled = true),
}

internal fun workerMode(args: Array<String>): WorkerMode? = when (args.toList()) {
    emptyList<String>() -> WorkerMode.STANDARD
    listOf("--extended") -> WorkerMode.EXTENDED
    listOf("--session") -> WorkerMode.SESSION
    listOf("--profile") -> WorkerMode.PROFILED
    listOf("--extended", "--profile") -> WorkerMode.EXTENDED_PROFILED
    else -> null
}

fun main(args: Array<String>) {
    isolate()
    val mode = workerMode(args) ?: exitProcess(43)
    // Both clients withhold the document until isolation has succeeded.
    if (mode == WorkerMode.SESSION || mode.profiled) reply(listOf(WorkerWire.HANDSHAKE))
    val profile = if (mode.profiled) WorkerProfile() else null
    try {
        val fields = try {
            render(mode, profile)
        } catch (_: QuotaExceeded) {
            exitProcess(42)
        } catch (failure: Exception) {
            listOf("failure", failure.message.orEmpty().take(1024))
        }
        reply(fields)
        if (profile != null && fields.first() == "done") reply(listOf(profile.encode()))
    } catch (_: Exception) {
        exitProcess(43)
    }
}
