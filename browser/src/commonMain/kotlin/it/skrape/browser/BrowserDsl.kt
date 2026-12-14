package it.skrape.browser

import it.skrape.SkrapeItDsl
import it.skrape.core.htmlDocument as parseHtmlDocument
import it.skrape.selects.Doc

@SkrapeItDsl
public class BrowserActions internal constructor() {
    internal val steps = mutableListOf<BrowserStep>()

    public fun fill(selector: String, value: String) {
        steps.add(BrowserStep.Fill(selector, value))
    }

    public fun click(selector: String) {
        steps.add(BrowserStep.Click(selector))
    }

    /** Sends [key] to the page's focused element. */
    public fun press(key: Key) {
        steps.add(BrowserStep.Press(key))
    }

    /**
     * Executes JavaScript statements in the current page and discards their result.
     * Use [waitFor] to observe DOM changes that the script schedules asynchronously.
     */
    public fun javascript(
        @Language("JavaScript", prefix = "(function () {\n", suffix = "\n})") source: String,
    ) {
        steps.add(BrowserStep.JavaScript(source))
    }

    public fun waitFor(selector: String) {
        steps.add(BrowserStep.WaitFor(selector))
    }
}

@SkrapeItDsl
public class BrowserScraper internal constructor(private val browser: BrowserBackend) {
    private val preparedRequest = BrowserRequest()

    public fun request(init: BrowserRequest.() -> Unit) {
        preparedRequest.init()
    }

    public suspend fun <T> response(init: suspend BrowserSnapshot.() -> T): T {
        val request = preparedRequest.copy(steps = preparedRequest.steps.toList())
        browser.capabilities(request.steps).validate(request.steps)
        return browser.render(request).init()
    }
}

public suspend fun <T> skrape(browser: BrowserBackend, init: suspend BrowserScraper.() -> T): T =
    BrowserScraper(browser).init()

public fun <T> BrowserSnapshot.htmlDocument(init: Doc.() -> T): T =
    parseHtmlDocument(html, url, init)
