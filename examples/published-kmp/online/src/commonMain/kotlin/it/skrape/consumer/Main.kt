package it.skrape.consumer

import it.skrape.browser.*
import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.ResourcePolicy
import it.skrape.cli.Recipe
import it.skrape.core.htmlDocument
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Request
import kotlinx.coroutines.*
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Duration.Companion.seconds

internal expect fun browser(args: Array<String>, allow: (String) -> Boolean): DomBackend
internal expect fun noChildren()

fun main(args: Array<String>) = runBlocking {
    val origin = args.last()
    val destinations = mutableListOf<String>()
    val backend = browser(args) { url ->
        destinations += url
        url.startsWith("$origin/")
    }

    checkQuote(origin, backend.withResourcePolicy(ResourcePolicy.BROWSER))
    val paths = listOf("/start", "/cart/offer", "/cart/order", "/cart/script", "/quote.js")
    check(destinations == paths.map { origin + it }) { "Missing policy check: $destinations" }
    noChildren()

    for (requests in listOf(listOf("/denied"), listOf("/shield", "/denied.js"))) {
        destinations.clear()
        expectFailure<BrowserFailure> { backend.render(BrowserRequest(origin + requests.first())) }
        check(destinations.dropLast(1) == requests.map { origin + it })
        check(destinations.last().endsWith("/forbidden"))
        noChildren()
    }

    // Both hops individually fit. A fresh timeout per resource would render successfully.
    expectFailure<BrowserTimeout> { backend.render(BrowserRequest("$origin/deadline", timeout = 4.seconds)) }
    noChildren()
    val trusted = backend.withResourcePolicy(ResourcePolicy.BROWSER_WITH_REQUESTS)
    checkCancellation(origin, trusted)
    noChildren()
    checkFailedClick(origin, trusted)
    noChildren()
    println("HTTP and DOM prices agree, policy, cancellation and cleanup passed")
}

private suspend fun checkQuote(origin: String, backend: DomBackend) {
    val response = HttpFetcher.fetch(Request(url = "$origin/quote", followRedirects = false))
    check(response.status.code == 200)
    val trace = backend.renderWithTrace(BrowserRequest("$origin/start", timeout = 15.seconds).apply {
        actions {
            click("#choose")
            waitFor("#price")
        }
    })
    check(trace.scriptErrors.isEmpty()) { trace.scriptErrors }
    check(trace.responses.map { it.status } == listOf(302, 200, 200, 302, 200))
    val page = trace.snapshot
    check(page.url == "$origin/cart/order" && page.navigation?.responseUrl == page.url)
    val recipe = Recipe.parse("""
        {"recipeVersion":1,"selector":"main","expectRows":1,
         "fields":[{"key":"price","css":"#price","expect":"one"}]}
    """.trimIndent())
    for (html in listOf(response.body, page.html)) {
        val price = htmlDocument(html).findSingle("#price").text
        check(price == "19.95")
        val result = recipe.evaluate(html)
        check(result.diagnostics.isEmpty())
        check(result.rows.single().getValue("price").jsonPrimitive.content == price)
    }
}

private suspend fun checkCancellation(origin: String, backend: DomBackend) = skrape(backend) {
    request {
        url = "$origin/cancel"
        timeout = 20.seconds
        actions { click("#submit") }
    }
    coroutineScope {
        val render = launch { response { html } }
        // The server acknowledges the POST before we cancel a worker blocked on its reply.
        val started = HttpFetcher.fetch(Request(url = "$origin/started", timeout = 12.seconds))
        check(started.body == "yes" && render.isActive)
        withTimeout(3.seconds) { render.cancelAndJoin() }
        check(render.isCancelled)
    }
    expectFailure<CancellationException> { response { html } }
    Unit
}

private suspend fun checkFailedClick(origin: String, backend: DomBackend) = skrape(backend) {
    request {
        url = "$origin/fail"
        actions { click("#submit") }
    }
    val failure = expectFailure<BrowserFailure> { response { html } }
    check(expectFailure<BrowserFailure> { response { html } } === failure)
}

private inline fun <reified T : Throwable> expectFailure(block: () -> Unit): T {
    val failure = runCatching { block() }.exceptionOrNull()
    if (failure !is T) throw failure ?: error("Expected ${T::class.simpleName}")
    return failure
}
