package it.skrape.browserpoc

import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.lightpanda.LightpandaBackend
import it.skrape.browser.moli.MoliFetchBackend

import it.skrape.browser.BrowserActions
import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.asFetcher
import it.skrape.browser.extract
import it.skrape.browser.htmlDocument
import it.skrape.browser.htmlunit.HtmlUnitBackend
import it.skrape.browser.playwright.PlaywrightBackend
import it.skrape.browser.skrape
import it.skrape.fetcher.extract
import it.skrape.fetcher.skrape
import it.skrape.fixtures.Fixtures
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.time.TimeSource
import kotlin.time.Duration.Companion.milliseconds

fun main(args: Array<String>): Unit = runBlocking {
    val backends = buildMap<String, () -> BrowserBackend> {
        put("htmlunit") { HtmlUnitBackend() }
        val chromium = System.getenv("SKRAPE_CHROMIUM")
        val playwrightAvailable = runCatching { Class.forName("com.microsoft.playwright.Playwright") }.isSuccess
        if (playwrightAvailable) put("playwright") { PlaywrightBackend(chromium?.let(Path::of)) }
        chromium?.let { put("cdp") { CdpBackend(Path.of(it)) } }
        System.getenv("SKRAPE_MOLI_CDP")?.let { put("moli-cdp") { CdpBackend(Path.of(it)) } }
        System.getenv("SKRAPE_MOLI")?.let { put("moli-fetch") { MoliFetchBackend(Path.of(it)) } }
        System.getenv("SKRAPE_LIGHTPANDA")?.let { put("lightpanda") { LightpandaBackend(Path.of(it)) } }
    }
    fun backend(name: String): BrowserBackend = requireNotNull(backends[name]) { "Backend unavailable: $name" }()

    when (args.firstOrNull() ?: "compare") {
        "compare" -> {
            val names = args.drop(1).ifEmpty { backends.keys.toList() }
            if ("lightpanda" !in backends) println("Lightpanda unavailable. Set SKRAPE_LIGHTPANDA to enable it.")
            if ("cdp" !in backends) println("Chromium CDP unavailable. Set SKRAPE_CHROMIUM to enable it.")
            compare(names.associateWith { if (it == "blood") configuredCdp(it) else backend(it) })
        }
        "live" -> {
            val (backendArgs, cases) = args.drop(1).partition { it.startsWith("--backend=") }
            val names = backendArgs.map { it.substringAfter('=') }.ifEmpty {
                listOf("lightpanda", "playwright") + backends.keys.filter { it == "cdp" }
            }
            compareLive(names.associateWith(::backend), cases)
        }
        "serve-remote" -> {
            require(args.size == 2) { "Usage: serve-remote <backend>" }
            serveRemoteFixture(backend(args[1]))
        }
        "serve-fixtures" -> Fixtures(port = 38716).use {
            println("Local fixtures at " + it.baseUrl)
            CountDownLatch(1).await()
        }
        "render" -> {
            require(args.size in 3..4) { "Usage: render <backend> <url> [ready-css-selector]" }
            val backend = backend(args[1])
            val steps = args.getOrNull(3)?.let { listOf(BrowserStep.WaitFor(it)) }.orEmpty()
            println(backend.render(BrowserRequest(args[2], steps)).html)
        }
        else -> error("Expected compare, live, render, serve-fixtures or serve-remote")
    }
}

internal suspend fun compare(backends: Map<String, BrowserBackend>) {
    var bloodFailures = 0
    Fixtures().use { fixtures ->
        val start = fixtures.baseUrl + "/start"
        for ((name, backend) in backends) {
            suspend fun scenario(label: String, run: suspend () -> Unit) {
                val passed = runScenario(label, run)
                if (name == "blood" && !passed) bloodFailures++
            }

            println(name)
            scenario("static HTML through skrape() DSL") {
                val text = skrape(backend.asFetcher()) {
                    request { url = fixtures.baseUrl + "/static" }
                    extract { "#static" { text } }
                }
                check(text == "Static fixture")
            }
            scenario("redirect, HTTP 418, custom header and two cookies") {
                val page = backend.render(BrowserRequest(start))
                check(page.url == fixtures.baseUrl + "/page") { "Wrong final URL: " + page.url }
                val meta = checkNotNull(page.navigation)
                check(meta.status == 418) { "Expected HTTP 418, got " + meta.status }
                check(meta.headers.any { (key, value) -> key.equals("X-Fixture", true) && value == "navigation" }) {
                    "Expected the final navigation header"
                }
                check(meta.cookiesFor(page.url).map { it.name }.toSet() == setOf("first", "second")) {
                    "Expected both final navigation cookies"
                }
                val raw = meta.headers.count { (key, _) -> key.equals("Set-Cookie", true) }
                if (raw != 2) throw UnsupportedOperationException("decoded both cookies, exposed $raw raw header value")
            }
            scenario("execute multiline JavaScript between form actions") {
                skrape(backend) {
                    request {
                        url = fixtures.baseUrl + "/plain-form"
                        actions {
                            fill("input[name=q]", "not the submitted query")
                            javascript("""
                                const field = document.querySelector('input[name=q]');
                                field.value = 'Kotlin';
                                field.setAttribute('data-script', 'ready');
                            """)
                            waitFor("[data-script=ready]")
                            click("button[type=submit]")
                            waitFor("#plain-result")
                        }
                    }
                    response {
                        check(url == fixtures.baseUrl + "/plain-result?q=Kotlin") { "Wrong form destination: $url" }
                    }
                    check(extract { "#plain-result" { text } } == "Kotlin")
                }
            }
            if (backend is HtmlUnitBackend) {
                scenario("submit a plain HTML form by clicking the button") {
                    submitPlainForm(backend, fixtures.baseUrl) { click("button[type=submit]") }
                }
                scenario("submit a plain HTML form with Enter") {
                    submitPlainForm(backend, fixtures.baseUrl) { press(Key.Enter) }
                }
                scenario("delayed ES module without an explicit wait") {
                    val page = backend.render(BrowserRequest(start))
                    check(page.htmlDocument { findSingle("#ready").text } == "async fetch completed") {
                        "Async DOM marker absent"
                    }
                }
                continue
            }
            scenario("delayed ES module and fetch") {
                val page = backend.render(BrowserRequest(start, listOf(BrowserStep.WaitFor("#ready"))))
                check(page.htmlDocument { findSingle("#ready").text } == "async fetch completed")
            }
            scenario("fill, click and read submitted DOM") {
                skrape(backend) {
                    request {
                        url = start
                        actions {
                            waitFor("#ready")
                            fill("input[name=name]", "skrape \"it\"")
                            click("button")
                            waitFor("#submitted")
                        }
                    }
                    extract {
                        check(findSingle("#submitted").text == "submitted:skrape \"it\"") {
                            "Submitted DOM marker absent"
                        }
                        val form = findSingle("form")
                        val inputTrusted = form.attribute("data-trusted-input") == "true"
                        val clickTrusted = form.attribute("data-trusted-click") == "true"
                        println("        DOM event isTrusted: input=$inputTrusted, click=$clickTrusted")
                        if (backend is CdpBackend) check(inputTrusted && clickTrusted) { "Expected browser-dispatched input events" }
                    }
                }
            }
            scenario("press Enter on the focused field to submit the form") {
                skrape(backend) {
                    request {
                        url = start
                        actions {
                            waitFor("#ready")
                            fill("input[name=name]", "keyboard")
                            press(Key.Enter)
                            waitFor("#submitted")
                        }
                    }
                    extract {
                        check(findSingle("form").attribute("data-trusted-enter") == "true") {
                            "Expected a browser Enter keydown on the field"
                        }
                        check(findSingle("#submitted").text == "submitted:keyboard")
                    }
                }
            }
            scenario("missing selector reaches a bounded timeout") {
                if (name == "blood") {
                    MissingPage().use { page ->
                        val negative = smokeCases(fixtures.baseUrl, page).single { it.name == "missing-selector" }
                        check(negative.run(backend) == "expected-timeout")
                    }
                    return@scenario
                }
                val error = runCatching {
                    backend.render(BrowserRequest(start, listOf(BrowserStep.WaitFor("#missing")), 2_500.milliseconds))
                }.exceptionOrNull()
                if (error is CancellationException) throw error
                check(error is BrowserTimeout) { error?.message ?: "Missing selector unexpectedly succeeded" }
            }
        }
    }
    check(bloodFailures == 0) { "$bloodFailures Blood Browser scenarios failed or were incomplete" }
}

private suspend fun submitPlainForm(
    backend: BrowserBackend,
    baseUrl: String,
    submit: BrowserActions.() -> Unit,
) {
    skrape(backend) {
        request {
            url = "$baseUrl/plain-form"
            actions {
                fill("input[name=q]", "Kotlin")
                submit()
                waitFor("#plain-result")
            }
        }
        response {
            check(url == "$baseUrl/plain-result?q=Kotlin") { "Wrong form destination: $url" }
        }
        check(extract { "#plain-result" { text } } == "Kotlin")
    }
}

private suspend fun runScenario(name: String, run: suspend () -> Unit): Boolean {
    val start = TimeSource.Monotonic.markNow()
    return try {
        run()
        println("  PASS  $name (" + start.elapsedNow().inWholeMilliseconds + " ms)")
        true
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        val label = if (error is UnsupportedOperationException) "PART" else "FAIL"
        val firstLine = error.message?.lineSequence()?.firstOrNull()
        println("  $label  $name (" + start.elapsedNow().inWholeMilliseconds + " ms) - $firstLine")
        false
    }
}
