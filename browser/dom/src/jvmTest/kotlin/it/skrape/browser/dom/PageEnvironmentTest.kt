package it.skrape.browser.dom

import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class PageEnvironmentTest {
    private val site = LocalPage()

    @Test
    suspend fun keepsListenerOrderAndSkipsReplacementRegistrationsDuringDispatch() {
        val page = site.visit(
            """
            <button></button>
            <script>
              const target = document.querySelector('button')
              const calls = []
              const later = { handleEvent(event) { calls.push('later') } }
              function first() {
                calls.push(this === target ? 'first' : 'wrong')
                if (calls.length === 1) {
                  target.removeEventListener('tick', later)
                  target.addEventListener('tick', later)
                }
              }
              target.addEventListener('tick', first)
              target.addEventListener('tick', first, { once: true })
              target.addEventListener('tick', later)
              target.addEventListener('tick', () => calls.push('once'), { once: true })
              target.dispatchEvent(new Event('tick'))
              target.dispatchEvent(new Event('tick'))
              for (const type of ['__proto__', 'constructor', 'toString']) {
                const fn = () => calls.push(type)
                target.addEventListener(type, fn)
                target.dispatchEvent(new Event(type))
                target.removeEventListener(type, fn)
                target.dispatchEvent(new Event(type))
              }
              document.title = calls.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "first/once/first/later/__proto__/constructor/toString"
    }

    @Test
    suspend fun skipsUnchangedStyleDeclarationsButStillReportsAttributeWrites() {
        val page = site.visit(
            """
            <div style="width:10px"></div>
            <script>
              const el = document.querySelector('div')
              const observer = new MutationObserver(() => {})
              observer.observe(el, { attributes: true, attributeOldValue: true })
              el.style.width = '10px'
              const initial = el.getAttribute('style')
              el.style.setProperty('width', '20px')
              el.style.setProperty('width', '20px')
              el.setAttribute('style', el.getAttribute('style'))
              document.title = [initial, ...observer.takeRecords().map(record => record.oldValue)].join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { findSingle("title").wholeText } toBe "width:10px/width:10px/width: 20px;"
    }

    @Test
    suspend fun roundsAxisLabelsAtDecimalTiesAndCarriesScientificExponents() {
        val page = site.visitScript(
            """
            const { format } = new Intl.NumberFormat('en-US', { maximumFractionDigits: 2 })
            const scientific = new Intl.NumberFormat('de-DE', { notation: 'scientific', maximumFractionDigits: 1 })
            const values = [1.005, -2.675, 999.999, 0.004, 0.005].map(format)
            document.title = [...values, scientific.format(9.99), scientific.format(2.5)].join('/')
            """,
        )
        page.htmlDocument { titleText } toBe "1.01/-2.68/1,000/0/0.01/1E1/2,5E0"
    }

    @Test
    suspend fun clampsNestedTimersWithoutDelayingIndependentCallbacks() {
        val page = site.visitScript(
            """
            const chain = [], siblings = [], repeated = []
            function tick() {
              chain.push(performance.now())
              if (chain.length < 8) setTimeout(tick, 0)
              else requestAnimationFrame(() => setTimeout(() => chain.push(performance.now())))
            }
            setTimeout(tick)
            for (let i = 0; i < 10; i++) setTimeout(() => siblings.push(performance.now()))
            let conversions = 0
            const handle = setInterval(() => {
              repeated.push(performance.now())
              if (repeated.length === 8) clearInterval(handle)
            }, { valueOf() { return ++conversions } })
            if (conversions !== 1) throw Error('Interval converted its delay more than once')
            setTimeout(() => Object.assign(document.documentElement.dataset, {chain, siblings, repeated}), 26)
            """,
        )
        val timers = page.htmlDocument { findSingle("html").dataAttributes }
        expectThat(timers).isEqualTo(
            mapOf(
                "data-chain" to "0,0,0,0,0,0,4,8,24",
                "data-siblings" to "0,0,0,0,0,0,0,0,0,0",
                "data-repeated" to "1,2,3,4,5,6,10,14",
            ),
        )
    }

    @Test
    suspend fun runsAnimationFramesThatUpdateTheDomAndReportsUnavailableGraphicsContexts() {
        val page = site.visit(
            """
            <canvas></canvas><output></output>
            <script>
              const canvas = document.querySelector('canvas')
              const ctx = canvas.getContext('2d')
              let frame = 0
              const cancelled = requestAnimationFrame(() => { throw Error('cancelled') })
              cancelAnimationFrame(cancelled)
              function tick(now) {
                ctx.fillRect(frame++, 0, 1, 1)
                if (frame < 5) return requestAnimationFrame(tick)
                const output = document.querySelector('output')
                output.textContent = [now, ctx.getImageData(4, 0, 1, 1).data[3],
                  canvas.getContext('webgl2') === null, canvas.getContext('webgpu') === null].join('/')
              }
              requestAnimationFrame(tick)
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { findSingle("output").wholeText } toBe "80/255/true/true"
    }

    @Test
    suspend fun formatsSupportedCurrencySymbolsAndRejectsUnsupportedFormats() {
        val page = site.visitScript(
            """
            const { format } = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2 })
            const german = new Intl.NumberFormat('de-DE')
            const scientific = new Intl.NumberFormat(undefined, { notation: 'scientific' })
            try {
              new Intl.NumberFormat('en-US', { style: 'currency', currency: 'XYZ' })
            } catch (error) {
              const values = [format(-1234.5), german.format(1234.5), scientific.format(0.00002)]
              const dollars = new Intl.NumberFormat('en-US', {
                style: 'currency', currency: 'USD', maximumFractionDigits: 0
              })
              const euros = new Intl.NumberFormat('de-DE', { style: 'currency', currency: 'EUR' })
              values.push(dollars.format(-2.5), euros.format(1234.5).replace('\u00a0', '_'))
              document.title = [...values, error.name].join('/')
            }
            """,
        )
        val amounts = page.htmlDocument { findSingle("title").wholeText.split('/') }
        expectThat(amounts).isEqualTo(listOf("-1,234.50", "1.234,5", "2E-5", "-$3", "1.234,50_€", "RangeError"))
    }

    @Test
    suspend fun readsOnlyLiveObjectUrlsFromTheCurrentRealmWithoutNetworkTraffic() {
        val page = site.visitScript(
            """
            const blob = new Blob(['café'], {type: 'text/plain'})
            const url = URL.createObjectURL(blob)
            fetch(url + '#fragment').then(async response => {
              URL.revokeObjectURL(url)
              const text = await response.text()
              try { await fetch(url) } catch (error) {
                document.title = [text, response.headers.get('content-length'), error.name].join('/')
              }
            })
            """,
        )
        page.htmlDocument { titleText } toBe "café/5/TypeError"
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    suspend fun readsSearchIndexAsUtf8BlobFromXhrAndFetch() {
        val page = site.visit(
            """
            <script>
              const xhr = new XMLHttpRequest()
              xhr.open("GET", "search.json")
              xhr.responseType = "blob"
              xhr.onload = async () => {
                const blob = xhr.response
                const label = JSON.parse(await blob.text()).title
                const extra = await (await fetch("extra")).blob()
                document.title = [blob instanceof Blob, blob.size, label, await extra.text()].join("/")
              }
              xhr.send()
            </script>
            """.trimIndent(),
            "/search.json" to """{"title":"ä🦊"}""",
            "/extra" to "done",
        )
        page.htmlDocument { titleText } toBe "true/18/ä🦊/done"
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/search.json", "/extra"))
    }

    @Test
    suspend fun appliesRulesInCascadeOrderAndReflectsMutationsInLiveComputedStyles() {
        val page = site.visit(
            """
            <style>
              /* A weaker rule after the ID cannot win. */
              #item { opacity: 0.6 }
              .card { opacity: 0.2 }
              .card, div > span { visibility: hidden !important }
              [data-open] > .card { visibility: visible !important }
              .muted { opacity: var(--dim) }
            </style>
            <div style="--dim: 0.3"><span id="item" class="card" style="visibility:visible"></span></div>
            <script>
              const item = document.querySelector('#item')
              const style = getComputedStyle(item)
              const values = [style.visibility, style.opacity]
              item.parentElement.setAttribute('data-open', '')
              values.push(style.getPropertyValue('visibility'))
              item.removeAttribute('id')
              item.className = 'card muted'
              values.push(style.opacity)
              document.querySelector('style').textContent = '.card { opacity: 0.8 }'
              values.push(style.opacity)
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "hidden/0.6/visible/0.3/0.8"
    }

    @Test
    suspend fun measuresNestedBoxesAndRespectsScrollAndDisplayNone() {
        val page = site.visit(
            """
            <style>
              body { margin: 0; height: 1600px }
              main { margin: 4px; padding: 12px 10px; border: 2px solid; width: 320px; height: 100px }
              section { width: 50%; height: 20px; box-sizing: border-box; padding: 2px }
            </style>
            <main><section></section><section></section></main>
            <script>
              const parent = document.querySelector('main')
              const last = parent.lastElementChild
              const bounds = last.getBoundingClientRect()
              const box = {
                parent: [parent.offsetWidth, parent.clientHeight], origin: [bounds.left, bounds.top],
                widths: [bounds.width, last.clientWidth, getComputedStyle(last).width]
              }
              scrollTo(0, 10)
              box.scrolled = last.getBoundingClientRect().top
              last.style.width = '200px'
              box.resized = last.offsetWidth
              parent.style.display = 'none'
              box.hidden = [last.offsetWidth, last.getClientRects().length]
              Object.assign(last.dataset, box)
            </script>
            """.trimIndent(),
        )
        val box = page.htmlDocument { findSingle("main > section:last-child").dataAttributes }
        expectThat(box).isEqualTo(
            mapOf(
                "data-parent" to "344,124", "data-origin" to "16,38", "data-widths" to "160,160,160px",
                "data-scrolled" to "28", "data-resized" to "200", "data-hidden" to "0,0",
            ),
        )
    }

    @Test
    suspend fun computesInitialIntersectionAndContentSizes() {
        val page = site.visit(
            """
            <div style="position:fixed; left:-50px; width:100px; height:40px"></div>
            <script>
              const target = document.querySelector('div')
              const values = []
              const report = value => { values.push(value); document.title = values.sort().join('/') }
              new ResizeObserver(([e]) => report(e.contentRect.width)).observe(target)
              new IntersectionObserver(([e]) => report(e.intersectionRatio)).observe(target)
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "0.5/100"
    }

    @Test
    suspend fun loadsExplicitStylesheetLinksThroughTheResourcePolicy() {
        val page = site.visit(
            """
            <main></main><script>
              const theme = document.createElement('link')
              theme.rel = 'stylesheet'
              theme.href = '/theme.css'
              theme.onload = () => {
                const main = document.querySelector('main')
                document.title = String(main.clientWidth)
                theme.remove()
                const denied = document.createElement('link')
                denied.rel = 'stylesheet'
                denied.href = 'https://other.test/style.css'
                denied.onerror = () => document.title += '/' + getComputedStyle(main).display
                document.head.append(denied)
              }
              document.head.append(theme)
            </script>
            """.trimIndent(),
            "/theme.css" to "main { display: inline-block; width: 170px }",
        )
        page.htmlDocument { titleText } toBe "170/block"
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/theme.css"))
    }

    @Test
    suspend fun decodesUtf8ViewsAndParsesCustomSchemesWithoutIssuingRequests() {
        val page = site.visitScript(
            """
            const data = new TextEncoder().encode('x🦊y')
            const result = new TextDecoder().decode(data.subarray(1, 5))
            const custom = new URL('app://')
            document.title = [data.length, result, custom.href, custom.origin].join(',')
            fetch(custom).catch(() => document.title += ',blocked')
            """,
        )
        page.htmlDocument { titleText } toBe "6,🦊,app://,null,blocked"
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    suspend fun exposesTrackMetadataAndReportsUnsupportedMediaPlayback() {
        val page = site.visit(
            """
            <video><track kind="captions" srclang="de"></video>
            <script>
              const video = document.querySelector('video')
              const track = video.textTracks[0]
              const svg = document.createElementNS('http://www.w3.org/2000/svg', 'a')
              video.play().catch(error => {
                document.title = [track.language, track.kind, track === video.firstChild.track,
                  video.paused, error.name, svg instanceof SVGAElement].join('/')
              })
            </script>
            """.trimIndent(),
        )
        page.htmlDocument { titleText } toBe "de/captions/true/true/NotSupportedError/true"
    }
}
