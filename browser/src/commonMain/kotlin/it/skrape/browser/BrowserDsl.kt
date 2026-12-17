package it.skrape.browser

import it.skrape.SkrapeItDsl
import it.skrape.core.htmlDocument as parseHtmlDocument
import it.skrape.selects.Doc
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@SkrapeItDsl
public class BrowserActions internal constructor() {
    internal val steps: List<BrowserStep>
        field = mutableListOf<BrowserStep>()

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
    private val execution = Mutex()
    private var outcome: Result<BrowserSnapshot>? = null

    /** Configure actions before the first render. Use a new skrape block to change the request. */
    public fun request(init: BrowserRequest.() -> Unit) {
        check(execution.tryLock()) { "Cannot configure a browser request during execution." }
        try {
            check(outcome == null) { "Page already rendered. Use a new skrape block to change the request." }
            preparedRequest.init()
        } finally {
            execution.unlock()
        }
    }

    /** Explicitly replay the configured actions and replace the snapshot, even after a failure. */
    public suspend fun render(): BrowserSnapshot = execute(refresh = true)

    /** Read the same render result as [extract]. The block runs outside the render lock. */
    public suspend fun <T> response(init: suspend BrowserSnapshot.() -> T): T =
        execute(refresh = false).init()

    private suspend fun execute(refresh: Boolean): BrowserSnapshot = execution.withLock {
        currentCoroutineContext().ensureActive()
        if (!refresh) outcome?.let { return@withLock it.getOrThrow() }
        // A failed or cancelled render may already have submitted the form.
        runCatching {
            val request = preparedRequest.snapshot()
            browser.capabilities(request.steps).validate(request)
            browser.render(request)
        }.also { outcome = it }.getOrThrow()
    }
}

/** Read the rendered HTML with the final URL as its base. No HTTP navigation metadata is required. */
public suspend fun <T> BrowserScraper.extract(read: Doc.() -> T): T =
    response { htmlDocument(read) }

public suspend fun <T> skrape(browser: BrowserBackend, init: suspend BrowserScraper.() -> T): T =
    BrowserScraper(browser).init()

public fun <T> BrowserSnapshot.htmlDocument(init: Doc.() -> T): T =
    parseHtmlDocument(html, url, init)
