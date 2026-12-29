package it.skrape.consumer

import it.skrape.browser.BrowserActions
import it.skrape.browser.dom.RenderedDocument
import it.skrape.core.htmlDocument

internal val quoteHtml = """
    <input id="sku"><button id="quote">Quote</button><output></output>
    <a id="buy" href="/checkout">Buy</a>
    <script>
      (() => {
        let calls = 0
        document.querySelector('#quote').onclick = () => {
          const sku = document.querySelector('#sku').value
          const output = document.querySelector('output')
          Promise.resolve().then(() => {
            output.textContent = sku + '/' + (++calls)
            output.id = 'ready'
          })
        }
      })()
    </script>
""".trimIndent()

internal data class Quotes(val values: List<String>, val destination: String, val completedSteps: Int)

/** Exercise the identical batches on both published implementations. */
internal suspend fun quoteTwice(snapshot: suspend (BrowserActions.() -> Unit) -> RenderedDocument): Quotes {
    check(snapshot { fill("#sku", "Grün 42") }.scriptErrors.isEmpty())
    val prices = List(2) {
        val frame = snapshot {
            click("#quote")
            waitFor("#ready")
        }
        htmlDocument(frame.html).findSingle("output").text
    }
    val next = snapshot {
        click("#buy")
        click("#missing")
    }
    val navigation = checkNotNull(next.navigation)
    return Quotes(prices, navigation.destination, navigation.completedSteps)
}
