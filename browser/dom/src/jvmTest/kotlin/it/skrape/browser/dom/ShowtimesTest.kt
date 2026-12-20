package it.skrape.browser.dom

import it.skrape.browser.extract
import it.skrape.browser.skrape
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.time
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

@Tag("dom-runtime")
internal class ShowtimesTest {
    @Test
    fun readsAvailableScreeningsAfterSelectingTomorrow() = runBlocking<Unit> {
        val html = """
            <button id="tomorrow">Tomorrow</button>
            <ul id="shows"><li><time>14:00</time></li></ul>
            <script>
              document.querySelector('#tomorrow').onclick = () => {
                const shows = document.querySelector('#shows')
                shows.innerHTML = '<li><time>18:30</time></li><li class="sold-out"><time>21:00</time></li>'
                shows.setAttribute('data-day', 'tomorrow')
              }
            </script>
        """.trimIndent()
        val shows = extractor { "#shows li:not(.sold-out)" { time { eachText } } }
        expectThat(htmlDocument(html, init = shows)).isEqualTo(listOf("14:00"))
        val browser = DomBackend(BundledRenderer(), { response(html) })
        val tomorrow = skrape(browser) {
            request {
                url = "https://cinema.example/"
                actions {
                    click("#tomorrow")
                    waitFor("#shows[data-day=tomorrow]")
                }
            }
            extract(shows)
        }
        expectThat(tomorrow).isEqualTo(listOf("18:30"))
    }
}
