package it.skrape.browser.dom

import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import strikt.assertions.isEqualTo
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat

@Tag("dom-runtime")
internal class PageHydrationFeaturesTest {
    private val site = LocalPage()

    @Test
    fun formatsCompleteGregorianDatesInUtcWithoutReadingTheHostLocale() = runBlocking<Unit> {
        val page = site.visitScript(
            """
            const date = new Date('2024-09-06T00:30:00+02:00')
            const options = { calendar: 'gregory', year: 'numeric', month: 'short', day: 'numeric', timeZone: 'UTC' }
            const { format } = new Intl.DateTimeFormat(['en'], options)
            const gb = new Intl.DateTimeFormat('en-GB', options)
            const de = new Intl.DateTimeFormat('de-DE', { ...options, day: '2-digit', month: 'long' })
            options.month = 'numeric'
            const invalid = (() => { try { format(NaN) } catch (e) { return e.name } })()
            document.title = [format(date), gb.format(+date), de.format(date),
              new Intl.DateTimeFormat('en-GB').format(date), invalid].join('|')
            """,
        )
        val labels = page.htmlDocument { findSingle("title").wholeText.split('|') }
        expectThat(labels).isEqualTo(
            listOf("Sep 5, 2024", "5 Sept 2024", "05. September 2024", "05/09/2024", "RangeError"),
        )
    }

    @Test
    fun rejectsUnsupportedDateFormatsAndExposesOnlyTheRequestedStyle() = runBlocking<Unit> {
        val page = site.visitScript(
            """
            const date = Date.UTC(2025, 2, 7)
            const formatter = Intl.DateTimeFormat('de-DE', {dateStyle:'medium'})
            const options = formatter.resolvedOptions()
            const result = document.documentElement.dataset
            result.label = formatter.format(date)
            result.zone = options.timeZone
            result.style = options.dateStyle
            result.year = 'year' in options
            const errors = []
            for (const extra of [{timeZone:'Europe/Berlin'}, {calendar:'hebrew'}, {hour:'numeric'}]) {
              try { new Intl.DateTimeFormat('en', extra) } catch (error) { errors.push(error.name) }
            }
            result.errors = errors
            """,
        )
        val result = page.htmlDocument { findSingle("html").dataAttributes }
        expectThat(result).isEqualTo(
            mapOf(
                "data-label" to "07.03.2025", "data-zone" to "UTC", "data-style" to "medium",
                "data-year" to "false", "data-errors" to "RangeError,RangeError,RangeError",
            ),
        )
    }

    @Test
    fun boundsPendingCallbacksAndReusesCancelledSlots() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div></div>
            <script>
              const target = document.querySelector('div')
              let resizes = 0, frames = 0
              const observe = () => {
                const observer = new ResizeObserver(() => resizes++)
                observer.observe(target)
                return observer
              }
              const frame = () => requestAnimationFrame(() => frames++)
              for (const [kind, register] of Object.entries({observe, frame})) {
                const first = register()
                for (let i = 1; i < 256; i++) register()
                try { register() } catch (error) { target.dataset[kind] = error.name }
                if (register === observe) first.unobserve(target)
                else cancelAnimationFrame(first)
                register()
              }
              setTimeout(() => Object.assign(target.dataset, {resizes, frames}), 32)
            </script>
            """.trimIndent(),
        )
        val result = page.htmlDocument { findSingle("div").dataAttributes }
        expectThat(result).isEqualTo(
            mapOf(
                "data-resizes" to "256", "data-frames" to "256",
                "data-observe" to "RangeError", "data-frame" to "RangeError",
            ),
        )
    }

    @Test
    fun scrollsTheViewportAndLeavesVisibleFixedAndHiddenTargetsAlone() = runBlocking<Unit> {
        val page = site.visit(
            """
            <style>body{margin:0;width:4000px;height:3000px}</style>
            <div id="target" style="position:absolute;left:1450px;top:1200px;width:100px;height:80px"></div>
            <div id="fixed" style="position:fixed;top:0;width:10px;height:10px"></div>
            <script>
              const target = document.querySelector('#target')
              const positions = target.dataset
              function move(step, options) {
                target.scrollIntoView(options)
                positions[step] = [scrollX, scrollY]
              }
              move('nearest', {block:'nearest'})
              move('visible', {block:'nearest'})
              move('center', {block:'center', inline:'center'})
              move('end', false)
              move('start', true)
              document.querySelector('#fixed').scrollIntoView()
              positions.fixed = [scrollX, scrollY]
              target.style.display = 'none'
              target.scrollIntoView()
              positions.hidden = [scrollX, scrollY]
            </script>
            """.trimIndent(),
        )
        val positions = page.htmlDocument { findSingle("#target").dataAttributes }
        expectThat(positions).isEqualTo(
            mapOf(
                "data-nearest" to "270,560", "data-visible" to "270,560",
                "data-center" to "860,880", "data-end" to "860,560",
                "data-start" to "860,1200", "data-fixed" to "860,1200", "data-hidden" to "860,1200",
            ),
        )
    }

    @Test
    fun deliversManyIndependentInitialObservationsWithoutStarvingTimers() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div style="width:40px;height:20px"></div>
            <script>
              const box = document.querySelector('div')
              let sizes = 0, visible = 0, timers = 0
              const counts = box.dataset
              for (let i = 0; i < 226; i++) {
                new ResizeObserver(([entry]) => {
                  if (entry.contentRect.width === 40) counts.resize = ++sizes
                }).observe(box)
              }
              new IntersectionObserver(([entry]) => {
                if (entry.isIntersecting) counts.intersection = ++visible
              }).observe(box)
              for (let i = 0; i < 36; i++) setTimeout(() => counts.timers = ++timers, 0)
            </script>
            """.trimIndent(),
        )
        val counts = page.htmlDocument { findSingle("div").dataAttributes }
        expectThat(counts).isEqualTo(mapOf("data-resize" to "226", "data-intersection" to "1", "data-timers" to "36"))
    }

    @Test
    fun aDisconnectedObserverDoesNotReceiveStaleTargets() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div id="a"></div><div id="b"></div>
            <script>
              const first = document.querySelector('#a')
              const second = document.querySelector('#b')
              const messages = []
              const observer = new ResizeObserver(entries => {
                messages.push(entries.map(entry => entry.target.id).join(','))
                observer.disconnect()
                if (messages.length === 1) observer.observe(second)
                document.title = messages.join(' → ')
              })
              observer.observe(second)
              observer.disconnect()
              observer.observe(first)
              observer.observe(first)
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "a → b"
    }
}
