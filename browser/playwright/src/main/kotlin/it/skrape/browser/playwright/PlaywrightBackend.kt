package it.skrape.browser.playwright

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.microsoft.playwright.Browser
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.PlaywrightException
import com.microsoft.playwright.Response
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.LoadState
import com.microsoft.playwright.options.Proxy
import com.microsoft.playwright.options.WaitForSelectorState
import com.microsoft.playwright.options.WaitUntilState
import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Navigation
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.ProxyCapabilities
import it.skrape.browser.validate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.file.Files
import java.nio.file.Path
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import it.skrape.fetcher.requestTimeoutMillis

/**
 * Runs each request in a fresh headless Chromium session on the JVM.
 *
 * The first render prepares Chromium Headless Shell in Playwright's browser cache.
 * Supply an executable or set [downloadIfMissing] to false to use a provisioned runtime.
 */
public class PlaywrightBackend @JvmOverloads constructor(
    private val executable: Path? = null,
    private val downloadIfMissing: Boolean = true,
) : BrowserBackend {
    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities = BrowserCapabilities(
        backend = "Playwright",
        actions = BrowserAction.entries.toSet(),
        navigation = NavigationCapabilities(BrowserSupport.CONDITIONAL),
        proxy = ProxyCapabilities(http = true, authentication = true, socks5 = true),
        requestHeaders = true,
    )

    /** Prepares Chromium ahead of the first render, for example before starting a server. */
    public suspend fun prepare() {
        require(executable == null || Files.isRegularFile(executable) && Files.isExecutable(executable)) {
            "Expected a runnable Chromium executable at $executable"
        }
        if (executable == null && downloadIfMissing && automaticChromiumDownloadAllowed()) {
            ChromiumInstall.prepare()
        }
    }

    @Suppress("InjectDispatcher")
    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        prepare()

        val deadline = RenderDeadline(requestTimeoutMillis(input.timeout))
        return try {
            withContext(Dispatchers.IO) {
                deadline.remainingMillis()
                // Acquire the driver before accepting interrupts so its initialization cannot lose the process handle.
                createDriver().use { driver -> renderWithinDeadline(driver, input, deadline) }
            }
        } catch (error: TimeoutError) {
            throw deadline.timeout(error)
        } catch (error: PlaywrightException) {
            throw BrowserFailure("Chromium could not render the page", error)
        }
    }

    private suspend fun renderWithinDeadline(
        driver: Playwright,
        request: BrowserRequest,
        deadline: RenderDeadline,
    ): BrowserSnapshot = withTimeoutOrNull(deadline.remainingMillis().milliseconds) {
        try {
            runInterruptible { render(driver, request, deadline) }
        } catch (error: PlaywrightException) {
            currentCoroutineContext().ensureActive()
            throw error
        }
    } ?: throw deadline.timeout()

    private fun createDriver(): Playwright = try {
        Playwright.create(Playwright.CreateOptions().setEnv(mapOf(SKIP_BROWSER_DOWNLOAD to "1")))
    } catch (error: PlaywrightException) {
        throw BrowserFailure("Could not start the Playwright driver", error)
    }

    private fun render(driver: Playwright, request: BrowserRequest, deadline: RenderDeadline): BrowserSnapshot {
        val launch = BrowserType.LaunchOptions()
            .setHeadless(true)
            .setChromiumSandbox(true)
            .setTimeout(deadline.remainingMillis().toDouble())
        executable?.let { launch.setExecutablePath(it.toAbsolutePath()) }
        val browser = try {
            driver.chromium().launch(launch)
        } catch (error: TimeoutError) {
            throw error
        } catch (error: PlaywrightException) {
            throw if (error.cause is InterruptedException) error else BrowserFailure(
                "Could not launch Chromium. Provision the matching Playwright browser and system dependencies.",
                error,
            )
        }
        browser.use {
            browser.newContext(request.contextOptions()).use { context ->
                val page = context.newPage()
                if (request.headers.isNotEmpty()) page.setOriginHeaders(request)
                val navigations = DocumentResponses(page)
                val response = page.navigate(
                    request.url,
                    Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                        .setTimeout(deadline.remainingMillis().toDouble()),
                )
                navigations.recordInitial(response)
                request.steps.forEach { step -> page.perform(step, deadline.remainingMillis().toDouble()) }
                page.waitForLoadState(
                    LoadState.DOMCONTENTLOADED,
                    Page.WaitForLoadStateOptions().setTimeout(deadline.remainingMillis().toDouble()),
                )
                val [url, html] = page.evaluate(SNAPSHOT_SCRIPT) as List<*>
                return BrowserSnapshot(html as String, url as String, navigations.snapshot(url))
            }
        }
    }
}

private fun BrowserRequest.contextOptions(): Browser.NewContextOptions = Browser.NewContextOptions().apply {
    proxyConfig?.let { config ->
        val gateway = Proxy(config.endpoint)
        config.username?.let { gateway.setUsername(it).setPassword(checkNotNull(config.password)) }
        setProxy(gateway)
    }
}

// Playwright route overrides follow redirects. CDP Fetch overrides apply to a single hop.
private fun Page.setOriginHeaders(request: BrowserRequest) {
    // Let Chromium normalize the hostname and default port on the blank page.
    val origin = evaluate("url => new URL(url).origin + '/'", request.url) as String
    val session = context().newCDPSession(this)
    session.on("Fetch.requestPaused") { event ->
        val paused = event.getAsJsonObject("request")
        val params = JsonObject().apply { addProperty("requestId", event.get("requestId").asString) }
        if (paused.get("url").asString.startsWith(origin)) {
            params.add("headers", mergeHeaders(paused.getAsJsonObject("headers"), request.headers))
        }
        session.send("Fetch.continueRequest", params)
    }
    session.send("Fetch.enable")
}

private fun mergeHeaders(original: JsonObject, extra: Map<String, String>): JsonArray {
    val merged = sortedMapOf<String, String>(String.CASE_INSENSITIVE_ORDER)
    original.entrySet().forEach { (val key, val value) -> merged[key] = value.asString }
    merged.putAll(extra)
    val result = JsonArray()
    merged.forEach { (key, value) ->
        result.add(JsonObject().apply {
            addProperty("name", key)
            addProperty("value", value)
        })
    }
    return result
}

private class RenderDeadline(private val timeoutMillis: Int) {
    private val start = TimeSource.Monotonic.markNow()

    fun remainingMillis(): Long {
        val remaining = timeoutMillis - start.elapsedNow().inWholeMilliseconds
        if (remaining <= 0) throw timeout()
        return remaining
    }

    fun timeout(cause: Throwable? = null): BrowserTimeout =
        BrowserTimeout("Chromium render exceeded $timeoutMillis ms", cause)
}

private class DocumentResponses(page: Page) {
    private var latest: Response? = null

    init {
        page.onResponse { response ->
            val request = response.request()
            if (!request.isNavigationRequest) return@onResponse
            val frame = try {
                request.frame()
            } catch (_: PlaywrightException) {
                // A navigation can be reported before its frame has been created.
                return@onResponse
            }
            if (frame == page.mainFrame()) record(response)
        }
    }

    fun recordInitial(response: Response?) {
        if (latest == null) response?.let(::record)
    }

    private fun record(response: Response) {
        val status = response.status()
        if (status !in NO_CONTENT..RESET_CONTENT) {
            latest = response
        }
    }

    fun snapshot(url: String): Navigation? = latest
        ?.takeIf { it.url().substringBefore('#') == url.substringBefore('#') && it.request().redirectedTo() == null }
        ?.let { response ->
            Navigation(
                status = response.status(),
                statusText = response.statusText(),
                headers = response.headersArray().map { it.name to it.value },
                responseUrl = response.url(),
            )
        }
}

private fun Page.perform(step: BrowserStep, timeout: Double) {
    when (step) {
        is BrowserStep.WaitFor -> locator(step.selector).waitFor(
            Locator.WaitForOptions().setState(WaitForSelectorState.ATTACHED).setTimeout(timeout),
        )
        is BrowserStep.Fill -> locator(step.selector).fill(step.value, Locator.FillOptions().setTimeout(timeout))
        is BrowserStep.Click -> locator(step.selector).click(Locator.ClickOptions().setTimeout(timeout))
        is BrowserStep.Press -> keyboard().press(step.key.name)
        is BrowserStep.JavaScript -> waitForFunction(
            "(function () { (function () {\n${step.source}\n})(); return true; })()",
            null,
            Page.WaitForFunctionOptions().setTimeout(timeout),
        ).dispose()
    }
}

private const val NO_CONTENT = 204
private const val RESET_CONTENT = 205

private const val SNAPSHOT_SCRIPT = """
    () => {
        const doctype = document.doctype ? new XMLSerializer().serializeToString(document.doctype) : '';
        return [location.href, doctype + document.documentElement.outerHTML];
    }
""".trimIndent()
