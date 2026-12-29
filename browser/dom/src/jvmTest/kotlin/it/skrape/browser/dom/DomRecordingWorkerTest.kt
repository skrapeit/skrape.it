package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import it.skrape.fetcher.Method
import it.skrape.fetcher.SkrapeResponse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import strikt.assertions.isTrue

@Tag("dom-runtime")
internal class DomRecordingWorkerTest {
    private val start = "https://shop.test/start"
    private val page = "https://shop.test/product"
    private val module = "https://shop.test/price.js"
    private val price = "https://shop.test/price"
    private val script = """
        async function readPrice() {
          const response = await fetch('/price')
          return (await response.json()).cents
        }
        async function update() {
          const before = await readPrice()
          const after = await readPrice()
          const output = document.querySelector('output')
          output.textContent = before + ' to ' + after
          output.id = 'ready'
        }
        update()
    """.trimIndent()

    @Test
    suspend fun recordsTheRedirectModuleAndRepeatedFetchesWithoutExtraRequests() {
        val request = BrowserRequest(start).apply { actions { waitFor("#ready") } }
        val ordinary = mutableListOf<String>()
        val snapshot = shop(ordinary).render(request)
        expectThat(snapshot.htmlDocument { findSingle("#ready").text }).isEqualTo("48900 to 49900")
        expectThat(ordinary.toList()).isEqualTo(listOf(start, page, module, price, price))

        val recorded = mutableListOf<String>()
        val recording = shop(recorded).record(request, source = "product") { hop -> hop.url in ordinary }
        expectThat(recorded.toList()).isEqualTo(ordinary)
        expectThat(recording.complete).isTrue()
        val entries = recording.entries
        expectThat(entries.map { it.url }).isEqualTo(ordinary)
        expectThat(entries.map { it.status }).isEqualTo(listOf(302, 200, 200, 200, 200))
        expectThat(entries.first().headers["location"]).isEqualTo(listOf(page))
        expectThat(entries.map { it.isDocument }).isEqualTo(listOf(true, true, false, false, false))
        expectThat(entries[2].body?.decodeToString()).isEqualTo(script)
        expectThat(entries.takeLast(2).all { it.exactBytes }).isTrue()
        expectThat(entries.takeLast(2).map { it.body?.decodeToString() }).isEqualTo(
            listOf("""{"cents":48900}""", """{"cents":49900}"""),
        )
    }

    private fun shop(requests: MutableList<String>): DomBackend {
        val prices = listOf(48900, 49900).iterator()
        return DomBackend(BundledRenderer(), { request ->
            check(request.method == Method.GET && !request.followRedirects)
            requests += request.url
            when (request.url) {
                start -> response("", 302, "Location" to page)
                page -> response("""<output></output><script type="module" src="/price.js"></script>""")
                module -> SkrapeResponse(
                    script, SkrapeResponse.Status(200, "OK"), "text/javascript", emptyMap(), cookies = emptyList(),
                )
                price -> SkrapeResponse.binary(
                    """{"cents":${prices.next()}}""".encodeToByteArray(),
                    SkrapeResponse.Status(200, "OK"), "application/json", emptyMap(), cookies = emptyList(),
                )
                else -> error("Unexpected request")
            }
        })
    }
}
