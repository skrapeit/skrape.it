package it.skrape.browser.dom

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.protocol.WorkerWire

internal object Offline : DocumentServices {
    override suspend fun resource(url: String): String? = null
    override fun cookies(): String = ""
    override fun setCookie(value: String) = Unit
}

/** One document. The owning session serializes batches and closes its worker on failure. */
internal class PageState(url: String) {
    private val origin = address(url)
    private var actionsLeft = WorkerWire.ACTIONS
    private var framesLeft = WorkerWire.FRAMES
    var finished: Boolean = false
        private set

    fun steps(actions: BrowserActions.() -> Unit): List<BrowserStep> {
        val steps = BrowserRequest().also { it.actions(actions) }.steps
        require(steps.size <= actionsLeft) { "Too many page actions" }
        actionsLeft -= steps.size
        return steps
    }

    suspend fun snapshot(
        protocol: WorkerProtocol,
        html: String,
        steps: List<BrowserStep>,
        capture: WorkerCapture? = null,
        services: DocumentServices = Offline,
    ): RenderedDocument {
        val result = protocol.exchange(origin.pageUrl(), html, steps, services, capture)
        val current = resourceAddress(result.url)
        requireBrowser(current != null && origin.sameOrigin(current), "Invalid history origin")
        framesLeft--
        finished = result.navigation != null || framesLeft == 0
        return result
    }
}
