package it.skrape.browser.dom

import it.skrape.browser.BrowserRequest
import it.skrape.browser.htmlDocument
import it.skrape.fetcher.Request
import it.skrape.fetcher.SkrapeResponse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo

private const val ORIGIN = "https://worker.test"

@Tag("dom-runtime")
internal class PrestartIsolationTest {
    @Test
    suspend fun navigationsShareCookiesWithinOneRenderAndStartWithFreshDocumentState() {
        inBothModes { renderer ->
            val site = TrialSite()
            val backend = DomBackend(renderer, { site.fetch(it) })
            val request = BrowserRequest("$ORIGIN/write").apply {
                actions {
                    click("#seeded")
                    waitFor("#checked")
                }
            }
            repeat(2) {
                site.hits.clear()
                val trace = backend.renderWithTrace(request)
                expectThat(site.hits).isEqualTo(mutableListOf(
                    "/write" to "",
                    "/middle" to "auth=http; client=script",
                    "/read" to "auth=http; client=script",
                ))
                expectThat(trace.responses.map { hop -> hop.isDocument }).isEqualTo(listOf(true, true, true))
                trace.checkFreshDocument(visibleCookie = "client=script")
            }
        }
    }

    @Test
    suspend fun newRendersDiscardHttpAndScriptCookiesStorageGlobalsAndOutstandingTimers() {
        inBothModes { renderer ->
            val site = TrialSite()
            val backend = DomBackend(renderer, { site.fetch(it) })
            val seed = BrowserRequest("$ORIGIN/write")
            val first = backend.renderWithTrace(seed)
            expectThat(first.scriptErrors).isEmpty()
            first.snapshot.htmlDocument { expectThat(findSingle("#seeded").text).isEqualTo("Continue") }

            val next = backend.renderWithTrace(BrowserRequest("$ORIGIN/read").apply { actions { waitFor("#checked") } })
            next.checkFreshDocument(visibleCookie = "")
            expectThat(site.hits).isEqualTo(mutableListOf("/write" to "", "/read" to ""))

            // Positive control. With one more timer drain in the original document the callback runs.
            val control = backend.renderWithTrace(seed.apply { actions { waitFor("#fired") } })
            expectThat(control.scriptErrors).isEmpty()
            control.snapshot.htmlDocument { expectThat(findSingle("#fired").text).isEqualTo("Continue") }
        }
    }

    @Test
    suspend fun appliesFreshHostAndScriptPoliciesToEveryLoadOfTheSamePage() {
        inBothModes { renderer ->
            val script = "$ORIGIN/policy.js"
            val request = BrowserRequest("$ORIGIN/policy")
            var policy = ""
            var allowScript = false
            var scriptLoads = 0
            val backend = DomBackend(
                renderer,
                fetch = {
                    when (it.url) {
                        request.url -> response(
                            """<title>blocked</title><script src="/policy.js"></script>""",
                            200, "Content-Security-Policy" to "script-src $policy",
                        )
                        script -> {
                            scriptLoads++
                            SkrapeResponse(
                                """try { eval("document.title = 'open'") } catch { document.title = 'limited' }""",
                                SkrapeResponse.Status(200, "OK"), "text/javascript", emptyMap(), cookies = emptyList(),
                            )
                        }
                        else -> error("Unexpected request")
                    }
                },
                allowUrl = { it == request.url || it == script && allowScript },
            ).withResourcePolicy(ResourcePolicy.BROWSER)

            suspend fun verify(sources: String, allowed: Boolean, title: String, loads: Int) {
                policy = sources
                allowScript = allowed
                val trace = backend.renderWithTrace(request)
                expectThat(trace.scriptErrors).isEmpty()
                expectThat(trace.snapshot.htmlDocument { titleText }).isEqualTo(title)
                expectThat(scriptLoads).isEqualTo(loads)
            }
            verify("'self'", true, "limited", 1)
            verify("'self' 'unsafe-eval'", true, "open", 2)
            verify("'none'", true, "blocked", 2)
            verify("'self'", false, "blocked", 2)
            verify("'self'", true, "limited", 3)
        }
    }

    private suspend fun inBothModes(check: suspend (ScriptRenderer) -> Unit) {
        for (prestart in listOf(false, true)) {
            withWorkerTrial(prestart = prestart, parallelism = 1) { renderer -> check(renderer) }
        }
    }

    private fun DomTrace.checkFreshDocument(visibleCookie: String) {
        expectThat(scriptErrors).isEmpty()
        expectThat(snapshot.url).isEqualTo("$ORIGIN/read")
        val result = snapshot.htmlDocument { findSingle("#checked") }
        expectThat(result.attribute("data-cookie")).isEqualTo(visibleCookie)
        expectThat(result.attribute("data-local")).isEqualTo("null")
        expectThat(result.attribute("data-session")).isEqualTo("null")
        expectThat(result.attribute("data-global")).isEqualTo("undefined")
        expectThat(result.attribute("data-timer")).isEqualTo("undefined")
    }
}

private class TrialSite {
    val hits = mutableListOf<Pair<String, String>>()

    fun fetch(request: Request): SkrapeResponse {
        val path = request.url.removePrefix(ORIGIN)
        hits += path to request.headers["Cookie"].orEmpty()
        return when (path) {
            "/write" -> response(writer, 200, "Set-Cookie" to "auth=http; HttpOnly; Path=/")
            "/middle" -> response("""<script>location.replace('/read')</script>""")
            "/read" -> response(reader)
            else -> error("Unexpected request")
        }
    }

    // The initial 250 ms of virtual time leave the writer's timer pending. A link click navigates
    // immediately. The reader advances past the old deadline before exposing its own state.
    private val writer = """
        <a href="/middle">Continue</a>
        <script>
          window.trial = 'written'
          localStorage.setItem('trial', 'local')
          sessionStorage.setItem('trial', 'session')
          document.cookie = 'auth=overwrite; Path=/'
          document.cookie = 'client=script; Path=/'
          setTimeout(() => {
            window.trialTimer = 'fired'
            document.cookie = 'late=timer; Path=/'
            document.querySelector('a').id = 'fired'
          }, 400)
          if (window.trial === 'written' && localStorage.getItem('trial') === 'local' &&
              sessionStorage.getItem('trial') === 'session' && document.cookie === 'client=script') {
            document.querySelector('a').id = 'seeded'
          }
        </script>
    """.trimIndent()

    private val reader = """
        <output></output>
        <script>
          setTimeout(() => {
            const result = document.querySelector('output')
            result.dataset.cookie = document.cookie
            result.dataset.local = String(localStorage.getItem('trial'))
            result.dataset.session = String(sessionStorage.getItem('trial'))
            result.dataset.global = typeof window.trial
            result.dataset.timer = typeof window.trialTimer
            result.id = 'checked'
          }, 450)
        </script>
    """.trimIndent()
}
