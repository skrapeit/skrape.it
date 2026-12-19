package it.skrape.browser.dom

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class PageEnvironmentTest {
    private val site = LocalPage()

    @Test
    fun roundsAxisLabelsAtDecimalTiesAndCarriesScientificExponents() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const { format } = new Intl.NumberFormat('en-US', { maximumFractionDigits: 2 })
              const scientific = new Intl.NumberFormat('de-DE', { notation: 'scientific', maximumFractionDigits: 1 })
              const values = [1.005, -2.675, 999.999, 0.004, 0.005].map(format)
              document.title = [...values, scientific.format(9.99), scientific.format(2.5)].join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>1.01/-2.68/1,000/0/0.01/1E1/2,5E0</title>")
    }

    @Test
    fun runsAnimationFramesThatUpdateTheDomAndReportsUnavailableGraphicsContexts() = runBlocking<Unit> {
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
        expectThat(page.html).contains("<output>80/255/true/true</output>")
    }

    @Test
    fun formatsSupportedCurrencySymbolsAndRejectsUnsupportedFormats() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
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
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>-1,234.50/1.234,5/2E-5/-$3/1.234,50_€/RangeError</title>")
    }

    @Test
    fun readsSearchIndexAsUtf8BlobFromXhrAndFetch() = runBlocking<Unit> {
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
        expectThat(page.html).contains("<title>true/18/ä🦊/done</title>")
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/search.json", "/extra"))
    }

    @Test
    fun appliesRulesInCascadeOrderAndReflectsMutationsInLiveComputedStyles() = runBlocking<Unit> {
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
        expectThat(page.html).contains("<title>hidden/0.6/visible/0.3/0.8</title>")
    }

    @Test
    fun measuresNestedBoxesAndRespectsScrollAndDisplayNone() = runBlocking<Unit> {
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
              const values = [parent.offsetWidth, parent.clientHeight, bounds.left, bounds.top, bounds.width, last.clientWidth]
              values.push(getComputedStyle(last).width)
              scrollTo(0, 10)
              values.push(last.getBoundingClientRect().top)
              last.style.width = '200px'
              values.push(last.offsetWidth)
              parent.style.display = 'none'
              values.push(last.offsetWidth, last.getClientRects().length)
              document.title = values.join('/')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>344/124/16/38/160/160/160px/28/200/0/0</title>")
    }

    @Test
    fun computesInitialIntersectionAndContentSizes() = runBlocking<Unit> {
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
        expectThat(page.html).contains("<title>0.5/100</title>")
    }

    @Test
    fun loadsExplicitStylesheetLinksThroughTheResourcePolicy() = runBlocking<Unit> {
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
        expectThat(page.html).contains("<title>170/block</title>")
        expectThat(site.requests.toList()).isEqualTo(listOf("/", "/theme.css"))
    }

    @Test
    fun decodesUtf8ViewsAndParsesCustomSchemesWithoutIssuingRequests() = runBlocking<Unit> {
        val page = site.visit(
            """
            <script>
              const data = new TextEncoder().encode('x🦊y')
              const result = new TextDecoder().decode(data.subarray(1, 5))
              const custom = new URL('app://')
              document.title = [data.length, result, custom.href, custom.origin].join(',')
              fetch(custom).catch(() => document.title += ',blocked')
            </script>
            """.trimIndent(),
        )
        expectThat(page.html).contains("<title>6,🦊,app://,null,blocked</title>")
        expectThat(site.requests.toList()).isEqualTo(listOf("/"))
    }

    @Test
    fun exposesTrackMetadataAndReportsUnsupportedMediaPlayback() = runBlocking<Unit> {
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
        expectThat(page.html).contains("<title>de/captions/true/true/NotSupportedError/true</title>")
    }
}
