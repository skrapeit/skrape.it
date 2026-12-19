package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import kotlinx.coroutines.*
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class DomPageSessionTest {
    private val html = """
        <button id="inc">0</button>
        <script>
          const button = document.querySelector('#inc')
          let value = 0
          button.onclick = () => Promise.resolve().then(() => button.textContent = String(++value))
          document.addEventListener('DOMContentLoaded', () => document.title += 'ready')
        </script>
    """.trimIndent()

    @Test
    fun keepsClosuresAndRunsLoadEventsOnce() = runBlocking<Unit> {
        DomPageSession(html).use { page ->
            expectThat(page.snapshot().html).contains(">0</button>")
            page.snapshot { javascript("value = 40") }
            page.snapshot { click("#inc") }
            val result = page.snapshot { click("#inc") }
            expectThat(result.html).contains(">42</button>")
            expectThat(result.html).contains("<title>ready</title>")
        }
        DomPageSession(html).use { fresh ->
            expectThat(fresh.snapshot { click("#inc") }.html).contains(">1</button>")
        }
    }

    @Test
    fun reportsNavigationWithoutLoadingIt() = runBlocking<Unit> {
        DomPageSession("<p>first</p>").use { page ->
            page.snapshot()
            val next = page.snapshot { javascript("location.href='/next'") }
            expectThat(next.navigation?.destination).isEqualTo("https://inline.invalid/next")
            expectThrows<IllegalStateException> { page.snapshot() }
        }
    }

    @Test
    fun closesAfterFailureOrExplicitClose() = runBlocking<Unit> {
        val page = DomPageSession(html)
        expectThrows<BrowserFailure> { page.snapshot { click("#missing") } }
        expectThrows<IllegalStateException> { page.snapshot() }
        page.close()
        DomPageSession("").use { it.close() }
    }

    @Test
    fun sessionsShareBudgetsAcrossFrames() = runBlocking<Unit> {
        DomPageSession("").use { page ->
            page.snapshot { repeat(63) { javascript("void 0") } }
            expectThrows<IllegalArgumentException> { page.snapshot { repeat(2) { click("a") } } }
            page.snapshot { javascript("void 0") }
        }
    }

    @Test
    fun keepsCanvasStateAndDoesNotPersistCookies() = runBlocking<Unit> {
        DomPageSession("<canvas></canvas>").use { page ->
            page.snapshot {
                javascript(
                    """
                    document.cookie = 'secret=one'
                    const ctx = document.querySelector('canvas').getContext('2d')
                    ctx.fillRect(0, 0, 1, 1)
                    """.trimIndent(),
                )
            }
            val result = page.snapshot {
                javascript(
                    """
                    const ctx = document.querySelector('canvas').getContext('2d')
                    document.title = ctx.getImageData(0, 0, 1, 1).data[3] + '/' + document.cookie
                    """.trimIndent(),
                )
            }
            expectThat(result.html).contains("<title>255/</title>")
        }
    }

    @Test
    fun closesAfterTheLastAllowedFrame() = runBlocking<Unit> {
        DomPageSession(html).use { page ->
            repeat(64) { page.snapshot() }
            expectThrows<IllegalStateException> { page.snapshot() }
        }
    }

    @Test
    fun cancellationReleasesTheBlockedReader() = runBlocking<Unit> {
        DomPageSession(html).use { page ->
            page.snapshot()
            val started = CompletableDeferred<Unit>()
            val job = launch {
                page.snapshot {
                    started.complete(Unit)
                    javascript("for (;;) {}")
                }
            }
            started.await()
            job.cancelAndJoin()
            expectThrows<IllegalStateException> { page.snapshot() }
        }
    }
}
