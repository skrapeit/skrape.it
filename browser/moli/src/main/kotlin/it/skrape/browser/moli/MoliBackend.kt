package it.skrape.browser.moli

import it.skrape.browser.BrowserAction
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserCapabilities
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserSupport
import it.skrape.browser.NavigationCapabilities
import it.skrape.browser.ProxyCapabilities
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.validate
import java.nio.file.Path

/**
 * Renders each request in a fresh Moli process. Fetch handles an optional CSS wait followed
 * by an optional JavaScript action. Other sequences use a private CDP pipe on Linux and macOS.
 * The complete sequence runs once, in order, in the same page. CDP navigation metadata is conditional.
 *
 * Supply [executable] for offline use or set [cacheDirectory] to override the managed runtime cache.
 */
public class MoliBackend @JvmOverloads constructor(
    executable: Path? = null,
    cacheDirectory: Path? = null,
) : BrowserBackend {
    private val fetch = MoliFetchBackend(executable, cacheDirectory)
    private val supportsPipe = System.getProperty("os.name").let {
        it.startsWith("Linux", ignoreCase = true) || it.startsWith("Mac", ignoreCase = true)
    }

    /** Resolves the supplied executable or installs the pinned release used by both modes. */
    public suspend fun prepare(): Path = fetch.prepare()

    override fun capabilities(steps: List<BrowserStep>): BrowserCapabilities =
        moliCapabilities(steps, supportsPipe)

    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        val input = request.snapshot()
        input.validate()
        capabilities(input.steps).validate(input)
        // Never replay a navigation or form submission on another transport after a failure.
        return if (input.steps.usesFetch()) fetch.renderFetch(input) else CdpBackend.forMoli(prepare()).render(input)
    }
}

private fun List<BrowserStep>.usesFetch(): Boolean = when (size) {
    0 -> true
    1 -> first() is BrowserStep.WaitFor || first() is BrowserStep.JavaScript
    2 -> first() is BrowserStep.WaitFor && last() is BrowserStep.JavaScript
    else -> false
}

internal fun moliCapabilities(steps: List<BrowserStep>, supportsPipe: Boolean): BrowserCapabilities {
    val fetch = steps.usesFetch()
    return BrowserCapabilities(
        backend = "Moli",
        actions = when {
            supportsPipe -> BrowserAction.entries.toSet()
            fetch -> setOf(BrowserAction.WAIT_FOR, BrowserAction.JAVASCRIPT)
            // A reversed or repeated script sequence also requires CDP.
            else -> setOf(BrowserAction.WAIT_FOR)
        },
        maxWaits = if (supportsPipe) null else 1,
        navigation = NavigationCapabilities(if (fetch) BrowserSupport.GUARANTEED else BrowserSupport.CONDITIONAL),
        proxy = ProxyCapabilities(http = true, socks5 = true),
    )
}
