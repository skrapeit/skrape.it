@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.consumer

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.dom.DomPageSession
import it.skrape.browser.dom.DomWorker
import it.skrape.browser.dom.DomFilledControl
import it.skrape.browser.dom.fillForEnter
import it.skrape.browser.dom.pressEnter
import it.skrape.core.htmlDocument
import kotlinx.coroutines.*
import okio.FileSystem
import okio.Path.Companion.toPath
import platform.posix.ECHILD
import platform.posix.WNOHANG
import platform.posix.WUNTRACED
import platform.posix.errno
import platform.posix.waitpid
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

// This standalone program has no worker role. Its host supplies a trusted digest and matching executable.
fun main(args: Array<String>) = runBlocking {
    val bytes = FileSystem.SYSTEM.read(args[0].toPath()) { readByteArray() }
    val digest = args[1]
    val worker = DomWorker(image = bytes, sha256 = digest)
    bytes[0] = bytes[0].inc()
    expectFailure<BrowserFailure> { DomWorker(bytes, digest) }
    val form = """<input id="region"><b id="quote">old</b>
        <script>document.getElementById('region').addEventListener('keydown', function() {
          document.getElementById('quote').textContent = this.value
        })</script>""".trimIndent()
    DomPageSession(worker, form).use { page ->
        lateinit var region: DomFilledControl
        page.snapshot { region = fillForEnter(id = "region", value = "No ' extra script") }
        val updated = page.snapshot { pressEnter(region) }
        check(htmlDocument(updated.html).findFirst("#quote").text == "No ' extra script")
        expectFailure<BrowserFailure> { page.snapshot { pressEnter(region) } }
    }
    noChildren()
    checkOnline(worker)
    noChildren()

    DomPageSession(worker, quoteHtml).use { page ->
        page.snapshot { fill("#sku", "sample") }
        val count = 20
        val elapsed = measureTime {
            repeat(count) {
                val result = page.snapshot { click("#quote") }
                check(result.scriptErrors.isEmpty() && result.navigation == null)
            }
        }
        println("Mean click plus snapshot over $count actions = ${elapsed / count}")
    }
    noChildren()

    repeat(4) {
        DomPageSession(worker, quoteHtml).use { page ->
            val expected = Quotes(listOf("Grün 42/1", "Grün 42/2"), "https://inline.invalid/checkout", 1)
            check(quoteTwice(page::snapshot) == expected)
            expectFailure<IllegalStateException> { page.snapshot() }
        }
        noChildren()
    }

    DomPageSession(worker, "<p>before</p>").use { page ->
        check(page.snapshot().scriptErrors.isEmpty())
        val started = CompletableDeferred<Unit>()
        val pending = launch {
            page.snapshot {
                javascript("for (;;) {}")
                started.complete(Unit)
            }
        }
        started.await()
        withTimeout(2.seconds) { pending.cancelAndJoin() }
        expectFailure<IllegalStateException> { page.snapshot() }
    }
    noChildren()

    if (args.size > 2) {
        fun fixture(case: String): DomWorker {
            val image = FileSystem.SYSTEM.read("${args[2]}/$case".toPath()) { readByteString() }
            return DomWorker(image.toByteArray(), image.sha256().hex())
        }
        cancelDuringExchange(fixture("pause_after_input"))
        for (case in listOf("incompatible", "malformed", "stall")) {
            DomPageSession(fixture(case), "private").use { page ->
                when (case) {
                    "stall" -> expectFailure<BrowserTimeout> { page.snapshot() }
                    "incompatible" -> expectFailure<BrowserFailure>("Incompatible") { page.snapshot() }
                    "malformed" -> expectFailure<BrowserFailure>("Invalid worker frame") { page.snapshot() }
                }
                expectFailure<IllegalStateException> { page.snapshot() }
            }
            noChildren()
        }
    }
    println("Offline session, navigation, cancellation and cleanup passed")
}

private suspend fun cancelDuringExchange(worker: DomWorker) = coroutineScope {
    DomPageSession(worker, "private").use { page ->
        val pending = launch { page.snapshot() }
        withTimeout(3.seconds) {
            // Wait for the worker's stop notification without reaping a live child.
            while (waitpid(-1, null, WNOHANG or WUNTRACED) <= 0) delay(5)
            check(waitpid(-1, null, WNOHANG) == 0)
        }
        withTimeout(1.seconds) { pending.cancelAndJoin() }
        check(pending.isCancelled)
        expectFailure<IllegalStateException> { page.snapshot() }
    }
    noChildren()
}

private inline fun <reified T : Throwable> expectFailure(reason: String = "", block: () -> Unit) {
    try {
        block()
    } catch (failure: Throwable) {
        if (failure !is T || reason !in failure.message.orEmpty()) throw failure
        return
    }
    error("Expected ${T::class.simpleName}")
}

private fun noChildren() {
    check(waitpid(-1, null, WNOHANG) == -1 && errno == ECHILD) { "Unreaped worker" }
}
