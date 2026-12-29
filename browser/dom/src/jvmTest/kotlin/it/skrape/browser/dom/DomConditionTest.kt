package it.skrape.browser.dom

import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.UnsupportedBrowserOperation
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import it.skrape.browser.render
import it.skrape.fetcher.SkrapeResponse
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isEqualTo
import strikt.assertions.isFalse
import strikt.assertions.isNotNull
import strikt.assertions.message
import kotlin.time.Duration.Companion.seconds

@Tag("dom-runtime")
internal class DomConditionTest {
    private val request = BrowserRequest("https://shop.test/")

    @Test
    suspend fun readsLiveShadowTextAfterVirtualTimersAndMicrotasksWithoutReplayingTheClick() {
        var requests = 0
        val backend = page {
            requests++
            """
            <div></div><output>0</output><button>Pick</button>
            <script>
                const root = document.querySelector("div").attachShadow({mode:"open"});
                root.innerHTML = "<p data-price='old'>old</p>";
                const price = root.querySelector("p");
                document.querySelector("button").onclick = () => {
                    const log = document.querySelector("output");
                    log.textContent = Number(log.textContent) + 1;
                    setTimeout(() => Promise.resolve().then(() => {
                        price.textContent = " 499 EUR";
                        price.setAttribute("data-price", "");
                    }), 920);
                };
            </script>
            """.trimIndent()
        }
        val snapshot = backend.render(request.plan {
            waitForCount(".absent", 0)
            waitForCount("p", 1)
            click("button")
            waitForText("p", "499", partial = true)
            waitForText("p", " 499 EUR")
            waitForAttribute("p", "data-price", "")
        })
        expectThat(requests).isEqualTo(1)
        expectThat(snapshot.htmlDocument { findSingle("output").text }).isEqualTo("1")
    }

    @Test
    suspend fun resumesOnTheDestinationAfterANavigationDuringAWait() {
        val path = mutableListOf<String>()
        val backend = page { url ->
            path += url
            if (url == request.url) {
                """
                <button>Buy</button>
                <script>
                    document.querySelector("button").onclick = () => setTimeout(() => location.href = "/done", 800);
                </script>
                """.trimIndent()
            } else {
                "<p id=done></p>"
            }
        }
        val snapshot = backend.render(request.plan { click("button"); waitForText("#done", "") })
        expectThat(path.toList()).isEqualTo(listOf(request.url, request.url + "done"))
        expectThat(snapshot.url).isEqualTo(request.url + "done")
    }

    @Test
    fun rejectsUnsupportedLayoutAndOverlongActionsBeforeNavigation() {
        val backend = page { error("Unexpected navigation") }
        expectThrows<UnsupportedBrowserOperation> {
            backend.render(request.plan { click("button"); waitForVisible("main") })
        }.message.isNotNull().contains("step 2")
        expectThrows<UnsupportedBrowserOperation> {
            backend.render(request.plan { click("button"); fill("input", "a".repeat(16_384)) })
        }.message.isEqualTo("Unsupported browser operation at step 2 (FILL)")
    }

    @Test
    fun refusesOtherRenderersBeforeAdvertisingConditions() {
        val renderer = ScriptRenderer { _, _, _, _ -> error("Unexpected render") }
        expectThrows<IllegalArgumentException> {
            DomBackend(renderer, { error("Unexpected navigation") }).withConditions()
        }
    }

    @Test
    fun missingAttributesAreDistinctFromEmptyValuesAndErrorsDoNotRevealInputs() {
        val backend = page { "<p id=private>private</p>" }
        val error = expectThrows<BrowserTimeout> {
            backend.render(request.copy(timeout = 1.seconds).plan { waitForAttribute("#private", "private", "") })
        }
        error.message.isNotNull().contains("step 1")
        error.message.isNotNull().and { get { contains("private") }.isFalse() }
        expectThrows<BrowserFailure> { backend.render(request.plan { waitForText("[", "private") }) }
            .message.isNotNull().contains("step 1")
    }

    private fun page(body: (String) -> String) = DomBackend(BundledRenderer(), {
        SkrapeResponse(body(it.url), SkrapeResponse.Status(200, "OK"), "text/html", emptyMap(), cookies = emptyList())
    }).withConditions()
}
