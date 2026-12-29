package it.skrape.script.host

import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.script.port.JavaScriptEngine
import it.skrape.script.port.JavaScriptRealm
import it.skrape.script.port.Resource
import it.skrape.script.port.Script
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.TestTimeSource

class WorkerProfileTest {
    @Test
    fun separatesLazyInitializationAndInlineAndExternalScriptsFromParsingAndParentWaits() {
        val clock = TestTimeSource()
        val profile = WorkerProfile(clock)
        val engine = JavaScriptEngine { host ->
            clock += 3.nanoseconds
            object : JavaScriptRealm {
                override fun bootstrap() {
                    clock += 5.nanoseconds
                }

                override fun evaluate(script: Script) {
                    when (script.source) {
                        "inline" -> {
                            clock += 17.nanoseconds
                            host.call("cookies", 0, "", "")
                        }
                        "external" -> clock += 19.nanoseconds
                        "action" -> clock += 23.nanoseconds
                    }
                }

                override fun close() {
                    clock += 100.nanoseconds
                }
            }
        }
        val resources = object : ResourceLoader {
            override val policy = ""
            override fun get(absoluteUrl: String, request: ResourceRequest): Resource {
                clock += 7.nanoseconds
                return profile.during(WorkerStage.PARENT) {
                    clock += 11.nanoseconds
                    Resource.Text("external")
                }
            }
        }
        val result = renderPage(
            "https://example.test/secret", """<script>inline</script><script src="/other.js"></script>""",
            listOf("action"), engine, resources,
            exchange = { _, _ ->
                profile.during(WorkerStage.PARENT) {
                    clock += 13.nanoseconds
                    "private"
                }
            },
            inspection = {
                clock += 29.nanoseconds
                0
            },
            profile = profile,
        )
        assertEquals("done", result.first())
        assertEquals("1", result[1])
        assertEquals("", result[5])
        assertEquals("v1 8 7 59 29 24", profile.encode())
    }

    @Test
    fun restoresTheOuterStageAfterAFailedCallbackAndExcludesIdleTime() {
        val clock = TestTimeSource()
        val profile = WorkerProfile(clock)
        clock += 100.nanoseconds
        profile.during(WorkerStage.PARSE) {
            clock += 7.nanoseconds
            assertFailsWith<IllegalStateException> {
                profile.during(WorkerStage.SCRIPT) {
                    clock += 5.nanoseconds
                    error("caught by the host")
                }
            }
            clock += 3.nanoseconds
        }
        clock += 100.nanoseconds
        assertEquals("v1 0 10 5 0 0", profile.encode())
    }

    @Test
    fun aStaticPageKeepsItsOriginalFieldsAndNeedsNoJavaScriptRealm() {
        fun render(profile: WorkerProfile?) = renderPage(
            "https://example.test/", "<p>private", emptyList(),
            JavaScriptEngine { error("Unexpected realm") },
            ResourceLoader { _, _ -> error("Unexpected resource") },
            exchange = { _, _ -> error("Unexpected exchange") },
            profile = profile,
        )
        val profile = WorkerProfile()
        assertEquals(render(null), render(profile))
        val line = profile.encode()
        assertTrue(line.length <= WorkerWire.PROFILE_BYTES)
        assertTrue(Regex("v1 [0-9]+ [0-9]+ 0 [0-9]+ 0").matches(line))
    }
}
