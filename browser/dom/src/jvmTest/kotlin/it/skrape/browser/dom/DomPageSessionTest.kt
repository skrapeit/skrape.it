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
    fun measuresLiveFramesWithoutModifyingTheDocument() = runBlocking<Unit> {
        val page = """
            <style>body{margin:8px} main{display:flex;gap:7px} p{width:50px;height:24px}</style>
            <main><p>First</p><p>Second</p></main>
            <script>Element.prototype.getBoundingClientRect = () => { throw Error('unexpected probe') }</script>
        """.trimIndent()
        DomPageSession(page).use { session ->
            val start = session.snapshot()
            val layout = session.inspect()
            expectThat(layout.document.html).isEqualTo(start.html)
            expectThat(layout.boxes.map { it.tag }).isEqualTo(listOf("body", "main", "p", "p", "script"))
            expectThat(layout.boxes[3].parent).isEqualTo(1)
            expectThat(layout.boxes[3].left).isEqualTo(65.0)
            session.snapshot { javascript("document.querySelector('p').style.width = '67px'") }
            expectThat(session.inspect().boxes[3].left).isEqualTo(82.0)
            val hidden = session.inspect { javascript("document.querySelector('main').style.display = 'none'") }
            expectThat(hidden.boxes[2].hidden).isEqualTo(true)
        }
    }

    @Test
    fun scriptAndStaticGeometryUseTheSameFontAndMarginRules() = runBlocking<Unit> {
        val markup = """
            <style>body{margin:32px} h1{height:48px;font-size:2em} p{line-height:1.5}</style>
            <h1>Title</h1><p>Text</p>
        """.trimIndent()
        val saved = DomPageSession.measureHtml(markup).boxes.last()
        expectThat(saved.top.toInt()).isEqualTo(101)
        expectThat(saved.height).isEqualTo(24.0)
        DomPageSession(markup).use { session ->
            val live = session.inspect {
                javascript(
                    """
                    const p = document.querySelector('p')
                    document.title = [Math.round(p.getBoundingClientRect().top), getComputedStyle(p).lineHeight].join('/')
                    """.trimIndent(),
                )
            }
            expectThat(live.document.html).contains("<title>101/24px</title>")
            expectThat(live.boxes.last().top).isEqualTo(saved.top)
        }
    }

    @Test
    fun gridChangesReachBothCssomAndTheNextInspection() = runBlocking<Unit> {
        val html = """
            <main style="display:grid; width:420px; gap:12px; grid-auto-rows:40px; grid-template-columns:repeat(2,1fr)">
                <a>A</a><a>B</a><a>C</a>
            </main>
        """.trimIndent()
        expectThat(DomPageSession.measureHtml(html).boxes.last().top).isEqualTo(60.0)
        DomPageSession(html).use { session ->
            val layout = session.inspect {
                javascript(
                    """
                    document.querySelector("main").style.gridTemplateColumns = "repeat(3, 1fr)"
                    document.title = document.querySelectorAll("a")[2].getBoundingClientRect().left
                    """.trimIndent(),
                )
            }
            expectThat(layout.boxes.last().left).isEqualTo(296.0)
            expectThat(layout.document.html).contains("<title>296</title>")
        }
    }

    @Test
    fun staticMeasurementsSkipScriptsAndMarkTruncation() = runBlocking<Unit> {
        val markup = "<p style='width:32px'>one</p><script>document.body.innerHTML = ''</script>"
        val layout = DomPageSession.measureHtml(markup)
        expectThat(layout.boxes[1].width).isEqualTo(32.0)
        expectThat(layout.document.html).isEqualTo(markup)
        expectThat(layout.truncated).isEqualTo(false)
        val large = DomPageSession.measureHtml("<p></p>".repeat(1024))
        expectThat(large.truncated).isEqualTo(true)
        expectThat(large.boxes.size).isEqualTo(1024)
    }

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
