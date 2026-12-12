package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Navigation
import it.skrape.browser.validate
import com.microsoft.playwright.BrowserType
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.TimeoutError
import com.microsoft.playwright.options.WaitForSelectorState
import com.microsoft.playwright.options.WaitUntilState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class PlaywrightBackend(private val executable: String? = null) : BrowserBackend {
    override suspend fun render(request: BrowserRequest): BrowserSnapshot = withContext(Dispatchers.IO) {
        request.validate()
        val deadline = Deadline(request.timeoutMillis)
        try {
            val options = Playwright.CreateOptions().setEnv(mapOf("PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD" to "1"))
            Playwright.create(options).use { driver ->
                val launch = BrowserType.LaunchOptions().setHeadless(true)
                    .setChromiumSandbox(true).setTimeout(deadline.remainingMillis().toDouble())
                executable?.let { launch.setExecutablePath(java.nio.file.Path.of(it)) }
                driver.chromium().launch(launch).use { browser ->
                    browser.newContext().use { context ->
                        val page = context.newPage()
                        val response = checkNotNull(
                            page.navigate(
                                request.url,
                                Page.NavigateOptions().setWaitUntil(WaitUntilState.DOMCONTENTLOADED)
                                    .setTimeout(deadline.remainingMillis().toDouble()),
                            ),
                        ) { "Chromium did not return a navigation response" }
                        val headers = response.headersArray().map { it.name to it.value }
                        request.steps.forEach { step -> page.perform(step, deadline.remainingMillis().toDouble()) }
                        BrowserSnapshot(page.content(), page.url(), Navigation(response.status(), response.statusText(), headers))
                    }
                }
            }
        } catch (error: TimeoutError) {
            throw BrowserTimeout("Chromium action exceeded its deadline", error)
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
                scriptExpression(step.source),
                null,
                Page.WaitForFunctionOptions().setTimeout(timeout),
            ).dispose()
        }
    }
}
