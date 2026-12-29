package it.skrape.consumer

import it.skrape.browser.BrowserRequest
import it.skrape.browser.dom.BundledRenderer
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.ScriptRenderer
import it.skrape.core.htmlDocument
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import it.skrape.selects.Doc
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue

class PublishedOfferWorkflowTest {
    private val page = "https://shop.test/offer"
    private val variant = "$page/256"
    private val script = "$variant.js"
    private val initial = """<main data-offer="NX1-128-BK"><span class="now" data-eur-cents="48900"></span></main>"""
    private val select = """
        document.querySelector('main').dataset.offer = 'NX1-256-BK'
        document.querySelector('.now').dataset.eurCents = '49900'
    """.trimIndent()
    private val saved = """
        $initial
        <button id="large">256 GB</button>
        <script>
          const button = document.querySelector('#large')
          let clicks = 0
          button.onclick = () => {
            button.dataset.clicks = String(++clicks)
            $select
            history.pushState({}, '', '$variant')
          }
        </script>
    """.trimIndent()

    @Test
    suspend fun selectsAVariantOnceAndRechecksItsPublicPageOffline() {
        expectThat(htmlDocument(saved).readOffer()).isEqualTo(Offer("NX1-128-BK", 48_900))
        val selected = Offer("NX1-256-BK", 49_900)
        val pages = mapOf(page to saved, variant to """$initial<script src="$script"></script>""", script to select)
        val calls = mutableListOf<String>()
        val renders = mutableListOf<String>()
        val bundled = BundledRenderer()
        val renderer = ScriptRenderer { url, html, steps, services ->
            renders += url
            bundled.render(url, html, steps, services).also { expectThat(it.scriptErrors).isEmpty() }
        }
        val browser = DomBackend(
            renderer,
            fetch = {
                expectThat(it.method).isEqualTo(Method.GET)
                calls += it.url
                SkrapeResponse(
                    pages.getValue(it.url), SkrapeResponse.Status(200, "OK"), contentType(it.url),
                    emptyMap(), cookies = emptyList(),
                )
            },
            allowUrl = pages::containsKey,
        )
        val clicked = browser.render(BrowserRequest(page).apply { actions { click("#large") } })
        expectThat(clicked.url).isEqualTo(variant)
        val result = htmlDocument(clicked.html)
        expectThat(result.findSingle("#large").attribute("data-clicks")).isEqualTo("1")
        expectThat(result.readOffer()).isEqualTo(selected)
        expectThat(calls.toList()).isEqualTo(listOf(page))

        // Strict replay accepts passive requests. Record the selected URL without repeating the click.
        val request = BrowserRequest(clicked.url).apply { actions { waitFor(".now[data-eur-cents='49900']") } }
        val recording = browser.record(request, source = "offer") { hop ->
            val url = hop.url ?: return@record false
            url in setOf(variant, script) && hop.status == 200 && hop.headers.isEmpty() &&
                hop.contentType == contentType(url) && hop.body?.decodeToString() == pages[url]
        }
        expectThat(recording.complete).isTrue()
        expectThat(recording.entries.map { it.url }).isEqualTo(listOf(variant, script))
        val offline = DomBackend(
            renderer, fetch = { error("Live request during replay") }, allowUrl = pages::containsKey,
        )
        val replayed = offline.replay(request, recording)
        expectThat(replayed.url).isEqualTo(variant)
        expectThat(htmlDocument(replayed.html).readOffer()).isEqualTo(selected)
        expectThat(calls.toList()).isEqualTo(listOf(page, variant, script))
        expectThat(renders.toList()).isEqualTo(listOf(page, variant, variant))
    }

    private data class Offer(val sku: String, val eurCents: Int)

    private fun contentType(url: String) = if (url == script) "text/javascript" else "text/html"

    private fun Doc.readOffer(): Offer {
        val row = findSingle("main[data-offer]")
        val sku = checkNotNull(row.attribute("data-offer"))
        val price = checkNotNull(row.findSingle(".now").attribute("data-eur-cents"))
        return Offer(sku, price.toInt())
    }
}
