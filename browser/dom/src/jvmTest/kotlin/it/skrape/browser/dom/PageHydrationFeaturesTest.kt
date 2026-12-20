package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains

@Tag("dom-runtime")
internal class PageHydrationFeaturesTest {
    private val site = LocalPage()

    @Test
    fun formatsCompleteGregorianDatesInUtcWithoutReadingTheHostLocale() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const date = new Date('2024-09-06T00:30:00+02:00')
              const options = { calendar: 'gregory', year: 'numeric', month: 'short', day: 'numeric', timeZone: 'UTC' }
              const { format } = new Intl.DateTimeFormat(['en'], options)
              const gb = new Intl.DateTimeFormat('en-GB', options)
              const de = new Intl.DateTimeFormat('de-DE', { ...options, day: '2-digit', month: 'long' })
              options.month = 'numeric'
              const invalid = (() => { try { format(NaN) } catch (e) { return e.name } })()
              document.title = [format(date), gb.format(+date), de.format(date),
                new Intl.DateTimeFormat('en-GB').format(date), invalid].join('|')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains(
            "<title>Sep 5, 2024|5 Sept 2024|05. September 2024|05/09/2024|RangeError</title>",
        )
    }

    @Test
    fun rejectsUnsupportedDateFormatsAndExposesOnlyTheRequestedStyle() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const date = Date.UTC(2025, 2, 7)
              const formatter = Intl.DateTimeFormat('de-DE', {dateStyle:'medium'})
              const options = formatter.resolvedOptions()
              const results = [formatter.format(date), options.timeZone, options.dateStyle, 'year' in options]
              for (const extra of [{timeZone:'Europe/Berlin'}, {calendar:'hebrew'}, {hour:'numeric'}]) {
                try { new Intl.DateTimeFormat('en', extra) } catch (error) { results.push(error.name) }
              }
              document.title = results.join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>07.03.2025/UTC/medium/false/RangeError/RangeError/RangeError</title>")
    }

    @Test
    fun boundsPendingCallbacksAndReusesCancelledSlots() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div></div>
            <script>
              const target = document.querySelector('div')
              const counts = [0, 0]
              const observe = () => {
                const observer = new ResizeObserver(() => counts[0]++)
                observer.observe(target)
                return observer
              }
              const frame = () => requestAnimationFrame(() => counts[1]++)
              for (const register of [observe, frame]) {
                const first = register()
                for (let i = 1; i < 256; i++) register()
                try { register() } catch (error) { counts.push(error.name) }
                if (register === observe) first.unobserve(target)
                else cancelAnimationFrame(first)
                register()
              }
              setTimeout(() => document.title = counts.join('/'), 32)
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>256/256/RangeError/RangeError</title>")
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
              const positions = []
              function move(options) {
                target.scrollIntoView(options)
                positions.push(scrollX, scrollY)
              }
              move({block:'nearest'})
              move({block:'nearest'})
              move({block:'center', inline:'center'})
              move(false)
              move(true)
              document.querySelector('#fixed').scrollIntoView()
              target.style.display = 'none'
              target.scrollIntoView()
              document.title = [...positions, scrollX, scrollY].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>270/560/270/560/860/880/860/560/860/1200/860/1200</title>")
    }

    @Test
    fun deliversManyIndependentInitialObservationsWithoutStarvingTimers() = runBlocking<Unit> {
        val page = site.visit(
            """
            <div style="width:40px;height:20px"></div>
            <script>
              const box = document.querySelector('div')
              let sizes = 0, visible = 0, timers = 0
              const report = () => { document.title = [sizes, visible, timers].join('/') }
              for (let i = 0; i < 226; i++) {
                new ResizeObserver(([entry]) => {
                  if (entry.contentRect.width === 40) sizes++
                  report()
                }).observe(box)
              }
              new IntersectionObserver(([entry]) => {
                if (entry.isIntersecting) visible++
                report()
              }).observe(box)
              for (let i = 0; i < 36; i++) setTimeout(() => { timers++; report() }, 0)
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>226/1/36</title>")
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
                document.title = messages.join('/')
              })
              observer.observe(second)
              observer.disconnect()
              observer.observe(first)
              observer.observe(first)
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>a/b</title>")
    }
}
