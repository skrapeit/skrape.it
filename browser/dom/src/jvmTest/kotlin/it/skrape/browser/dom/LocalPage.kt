package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import strikt.api.expectThat
import strikt.assertions.isEmpty

internal class LocalPage {
    val origin = "https://scripts.test"
    private val worker = BundledRenderer()
    val requests = mutableListOf<String>()

    suspend fun visit(
        html: String,
        vararg resources: Pair<String, String>,
        configure: BrowserRequest.() -> Unit = {},
    ): BrowserSnapshot {
        val pages = mapOf("/" to html, *resources)
        val browser = DomBackend(worker, { request ->
            val path = request.url.removePrefix(origin)
            requests += path
            response(pages.getValue(path))
        })
        val trace = browser.renderWithTrace(BrowserRequest("$origin/").apply(configure))
        expectThat(trace.scriptErrors).isEmpty()
        return trace.snapshot
    }
}
