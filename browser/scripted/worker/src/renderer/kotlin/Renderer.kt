@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.script.host

import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import it.skrape.script.nativeapi.*
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.ResourceLoader
import it.skrape.script.port.Script
import it.skrape.script.port.ScriptKind
import kotlin.system.exitProcess

private const val MIB = 1024 * 1024
private val bootstrapScript = Script(HOST_JS, "host.js", ScriptKind.HOST)
private fun input(length: Int): ByteArray = ByteArray(length).also { bytes ->
    if (length > 0) bytes.usePinned { require(skrape_read(it.addressOf(0), length) == length) }
}

private fun number(limit: Int): Int {
    val n = input(4).fold(0) { sum, byte -> (sum shl 8) or (byte.toInt() and 255) }
    require(n in 0..limit)
    return n
}

private fun field(limit: Int) = input(number(limit)).decodeToString(throwOnInvalidSequence = true)

private fun address() = validatedAddress(field(8192))

private fun send(bytes: ByteArray) {
    if (bytes.isNotEmpty()) bytes.usePinned { check(skrape_send(it.addressOf(0), bytes.size) == 1) }
}

private fun reply(fields: List<String>) {
    val data = fields.map { it.encodeToByteArray() }
    require(data.sumOf { it.size + 4 } <= 4 * MIB)
    for (bytes in data) {
        send(ByteArray(4) { (bytes.size ushr (24 - it * 8)).toByte() })
        send(bytes)
    }
}

// Parent owns all I/O. Only bounded requests can cross the pipe, never a socket.
private class ParentSession : ResourceLoader {
    private var bytesLeft = 12 * MIB
    private var messages = 256

    fun exchange(kind: String, payload: String): String {
        require(--messages >= 0 && payload.length <= 8192)
        reply(listOf(kind, payload))
        val size = number(minOf(bytesLeft, 4 * MIB + 1))
        bytesLeft -= size
        return input(size).decodeToString(throwOnInvalidSequence = true)
    }

    override fun get(absoluteUrl: String): String? =
        exchange("get", absoluteUrl).takeIf { it.startsWith("+") }?.drop(1)
}

private fun render(engine: JavaScriptEngine): List<String> {
    val url = address()
    val html = field(4 * MIB)
    val steps = List(number(64)) { field(16384) }
    val session = ParentSession()
    PageHost(url, engine, session, resolver, bootstrapScript, exchange = session::exchange).use { host ->
        val parser = Parser(HtmlTreeBuilder()).apply {
            scriptingEnabled = true
            externalScripts = true
            scriptHandler = host::execute
        }
        val document = parser.parseInput(html, url)
        val finalUrl = host.snapshot(document, steps)
        return listOf(
            "done", host.consumed.toString(), host.destination.orEmpty(),
            validatedAddress(finalUrl), document.snapshotHtml(), host.errors.joinToString("\n"),
        )
    }
}

fun main(args: Array<String>) {
    if (skrape_lockdown() != 1) exitProcess(71)
    try {
        val fields = try {
            render(engineFor(args.single()))
        } catch (_: QuotaExceeded) {
            exitProcess(42)
        } catch (failure: Exception) {
            listOf("failure", failure.message.orEmpty().take(1024))
        }
        reply(fields)
    } catch (_: Exception) {
        exitProcess(43)
    }
}
