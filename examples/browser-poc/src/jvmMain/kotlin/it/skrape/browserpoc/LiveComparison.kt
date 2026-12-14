package it.skrape.browserpoc

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.Key
import it.skrape.browser.htmlDocument
import it.skrape.browser.skrape
import java.net.URI
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.seconds

private data class LiveScenario(
    val id: String,
    val name: String,
    val request: BrowserRequest.() -> Unit,
    val verify: BrowserSnapshot.() -> Unit,
)

private val terminalColor = Regex("\u001B\\[[0-9;]*m")

private val liveScenarios = listOf(
    LiveScenario(
        "hn-search",
        "Hacker News Search: update Algolia results",
        request = {
            url = "https://hn.algolia.com/?q=postgresql"
            actions {
                waitFor("input.SearchInput")
                fill("input.SearchInput", "kotlin")
                waitFor(".Story_title a[href$='item?id=14361425']")
            }
        },
    ) {
        val title = htmlDocument { findFirst(".Story_title a[href$='item?id=14361425']").text }
        check("Android now supports Kotlin" in title) { "Expected the new Kotlin search result" }
    },
    wikipediaSearch("wikipedia-form", "Wikipedia: submit portal search by clicking the button") {
        click("#search-form button[type=submit]")
    },
    wikipediaSearch("wikipedia-enter", "Wikipedia: submit portal search with Enter") {
        press(Key.Enter)
    },
    LiveScenario(
        "owid-table",
        "Our World in Data: switch the life-expectancy chart to the data table",
        request = {
            url = "https://ourworldindata.org/grapher/life-expectancy"
            actions {
                waitFor("[role=tab][aria-label=Table]")
                click("[role=tab][aria-label=Table]")
                waitFor("[role=tab][aria-label=Table][aria-selected=true]")
                waitFor("table tbody tr:first-child")
            }
        },
    ) {
        val table = htmlDocument { findFirst("table").text }
        check("Country or region" in table && "years" in table) { "Expected the live chart's data table" }
    },
    LiveScenario(
        "mdn-theme",
        "MDN: open the theme menu through an open shadow root",
        request = {
            url = "https://developer.mozilla.org/en-US/search?q=grid"
            actions {
                waitFor("mdn-color-theme mdn-dropdown[loaded]")
                click("mdn-color-theme button[aria-label='Switch color theme']")
                waitFor("mdn-color-theme button[aria-label='Switch color theme'][aria-expanded=true]")
            }
        },
    ) {
        htmlDocument { findFirst("mdn-color-theme") }
    },
    LiveScenario(
        "openfreemap-style",
        "OpenFreeMap: select the Bright style and initialize the MapLibre map",
        request = {
            url = "https://openfreemap.org/"
            actions {
                waitFor("button[data-style=liberty]")
                click("button[data-style=liberty]")
                waitFor("canvas.maplibregl-canvas")
                click("button[data-style=bright]")
                waitFor("button[data-style=bright][aria-pressed=true]")
                waitFor("canvas.maplibregl-canvas")
            }
        },
    ) {
        htmlDocument { findFirst("canvas.maplibregl-canvas[width][height]") }
    },
)

private fun wikipediaSearch(
    id: String,
    name: String,
    submit: BrowserActions.() -> Unit,
): LiveScenario = LiveScenario(
    id,
    name,
    request = {
        url = "https://www.wikipedia.org/"
        actions {
            waitFor("#searchInput")
            fill("#searchInput", "Kotlin (programming language)")
            submit()
            waitFor("#firstHeading")
        }
    },
) {
    val finalUrl = URI(url)
    val article = finalUrl.path in setOf("/wiki/Kotlin", "/wiki/Kotlin_(programming_language)")
    htmlDocument {
        val heading = findFirst("#firstHeading").text
        val body = findFirst("#mw-content-text").text
        check(finalUrl.host == "en.wikipedia.org" && article && heading == "Kotlin" && "statically typed" in body) {
            "Expected the Kotlin programming-language article, got '$heading' at $finalUrl"
        }
    }
}

internal suspend fun compareLive(backends: Map<String, BrowserBackend>, scenarioIds: List<String>) {
    val requested = scenarioIds.ifEmpty { liveScenarios.map { it.id } }
    for (id in requested) {
        val scenario = requireNotNull(liveScenarios.find { it.id == id }) {
            "Unknown live scenario '$id'. Available: " + liveScenarios.joinToString { it.id }
        }
        println(scenario.id + " | " + scenario.name)
        coroutineScope {
            backends.map { (name, backend) ->
                async { "$name | " + runLiveScenario(backend, scenario) }
            }.awaitAll().forEach(::println)
        }
    }
}

private suspend fun runLiveScenario(backend: BrowserBackend, scenario: LiveScenario): String {
    val started = TimeSource.Monotonic.markNow()
    return try {
        val finalUrl = skrape(backend) {
            request {
                timeout = 15.seconds
                scenario.request(this)
            }
            response {
                scenario.verify(this)
                url
            }
        }
        "PASS | " + started.elapsedNow().inWholeMilliseconds + " ms | " + finalUrl
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        val lines = error.message.orEmpty().replace(terminalColor, "").lineSequence().map(String::trim).toList()
        val reason = lines.firstOrNull { it.startsWith("message='") }?.removePrefix("message='")?.trimEnd('.')
            ?: lines.firstOrNull { it.isNotBlank() } ?: error::class.simpleName
        "FAIL | " + started.elapsedNow().inWholeMilliseconds + " ms | " + reason
    }
}
