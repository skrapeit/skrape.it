@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.poc

import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.select
import it.skrape.internal.parser.nodes.text
import it.skrape.poc.launcher.*
import it.skrape.script.host.main as render
import kotlinx.cinterop.*
import platform.posix.getpid
import kotlin.system.exitProcess

private const val PAGE = "https://fixture.invalid/shop"
private const val SHOP = """
    <!doctype html><meta charset="utf-8">
    <input id="zip"><button id="size">256 GB</button><button id="next">Next</button>
    <output id="quote">128 GB</output>
    <script>
    (() => {
        let count = 0
        document.querySelector('#size').onclick = () => {
            const n = ++count
            fetch('/quote').then(r => r.text()).then(amount => setTimeout(() => {
                const out = document.querySelector('#quote')
                out.textContent = document.querySelector('#zip').value + '/' + n + '/' + amount
                out.setAttribute('data-size', '256')
            }, 40))
        }
        document.querySelector('#next').onclick = () => { location.href = '/details' }
    })()
    </script>
"""

// Fixed fixture actions only. The public CLI must use the library's typed step encoder.
private const val CLICK = "actionTarget('#size').click()"
private const val WAIT = """drainTasks(250);if(!actionTarget('#quote[data-size="256"]'))throw Error('missing target')"""
private const val NEXT = "actionTarget('#next').click()"

private class Channel(private val child: ProbeChild) {
    var requests = 0
        private set

    private fun transfer(bytes: ByteArray, sending: Boolean): ByteArray {
        if (bytes.isNotEmpty()) bytes.usePinned {
            check(probe_transfer(child.ptr, it.addressOf(0), bytes.size, if (sending) 1 else 0) == 1) {
                "worker closed the pipe or timed out"
            }
        }
        return bytes
    }

    private fun number(value: Int) {
        transfer(ByteArray(4) { (value ushr (24 - 8 * it)).toByte() }, true)
    }

    private fun send(value: String) {
        val bytes = value.encodeToByteArray()
        number(bytes.size)
        transfer(bytes, true)
    }

    private fun read(limit: Int): String {
        val length = transfer(ByteArray(4), false).fold(0) { n, b -> (n shl 8) or (b.toInt() and 255) }
        check(length in 0..limit) { "invalid worker field" }
        return transfer(ByteArray(length), false).decodeToString(throwOnInvalidSequence = true)
    }

    fun open() {
        send(PAGE)
        send(SHOP)
        number(WorkerWire.SESSION)
    }

    fun batch(vararg steps: String, navigate: Boolean = false): String {
        number(steps.size)
        steps.forEach(::send)
        var kind = read(32)
        while (kind == "resource") {
            val (request, url) = ResourceRequest.decode(read(WorkerWire.REQUEST_BYTES))
            check(request.destination == Destination.FETCH && request.fetch.method == "GET")
            check(url == "https://fixture.invalid/quote" && requests < 2)
            requests++
            send("${WorkerWire.TEXT}2000\n50190")
            kind = read(32)
        }
        if (kind == "failure") {
            read(4096)
            error("worker rejected action")
        }
        check(kind == if (navigate) "done" else "frame") { "unexpected worker reply" }
        check(read(16).toInt() == if (navigate) 1 else steps.size)
        check(read(WorkerWire.URL_BYTES) == if (navigate) "https://fixture.invalid/details" else "")
        check(read(WorkerWire.URL_BYTES) == PAGE)
        val html = read(WorkerWire.DOCUMENT_BYTES)
        check(read(4096).isEmpty()) { "page script error" }
        return Parser.parse(html, PAGE).select("output#quote").single().text()
    }
}

private fun demo(zip: String, missing: Boolean) = memScoped {
    val child = alloc<ProbeChild>()
    check(probe_start(child.ptr, PROFILE) == 1) { "worker launch failed" }
    var finished = false
    val pid = child.pid
    val channel = Channel(child)
    val quote = try {
        check(pid != getpid())
        channel.open()
        check(channel.batch() == "128 GB")
        // The only parameter is validated as five ASCII digits before the worker starts.
        check(channel.batch("fillControl(actionTarget('#zip'),'$zip')") == "128 GB")
        if (missing) {
            channel.batch(WAIT)
            error("stale quote accepted")
        }
        check(channel.batch(CLICK, WAIT) == "$zip/1/50190")
        channel.batch(CLICK)
        val updated = channel.batch(WAIT)
        check(updated == "$zip/2/50190" && channel.requests == 2)
        check(channel.batch() == updated && channel.requests == 2)
        check(channel.batch(NEXT, CLICK, navigate = true) == updated && channel.requests == 2)
        finished = true
        updated.split('/')
    } finally {
        val cleanExit = probe_finish(child.ptr, if (finished) 1 else 0)
        if (finished) check(cleanExit == 1) { "worker did not exit cleanly" }
    }
    val (postcode, clicks, amount) = quote
    println(
        """{"host":${getpid()},"worker":$pid,"zip":"$postcode","clicks":$clicks,"requests":${channel.requests},"totalMinor":$amount}""",
    )
}

fun main(args: Array<String>) {
    if (args.singleOrNull() == "--dom-worker") {
        if (probe_channel() != 1) exitProcess(71)
        return render(emptyArray())
    }
    val mode = args.firstOrNull()
    val zip = args.getOrNull(1) ?: "10115"
    if (mode !in listOf("demo", "missing") || args.size > 2 || zip.length != 5 || zip.any { it !in '0'..'9' }) {
        platform.posix.fputs("usage: skrape (demo | missing) [five-digit-postcode]\n", platform.posix.stderr)
        exitProcess(2)
    }
    try {
        demo(zip, missing = mode == "missing")
    } catch (e: IllegalStateException) {
        platform.posix.fputs("probe failed: ${e.message}\n", platform.posix.stderr)
        exitProcess(1)
    }
}
