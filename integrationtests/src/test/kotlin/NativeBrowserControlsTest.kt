import com.sun.net.httpserver.HttpServer
import it.skrape.browser.BrowserFailure
import it.skrape.browser.BrowserPlanBuilder
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.cdp.CdpBackend
import it.skrape.browser.htmlDocument
import it.skrape.browser.plan
import it.skrape.browser.render
import java.net.InetSocketAddress
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode.SAME_THREAD
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import strikt.api.expectThat
import strikt.api.expectThrows
import strikt.assertions.isEqualTo
import strikt.assertions.message

@Tag("native-browser-runtime")
@Execution(SAME_THREAD)
class NativeBrowserControlsTest {
    private val browser = CdpBackend(Path.of(checkNotNull(System.getenv("SKRAPE_CHROMIUM"))))

    @Test
    suspend fun changingControlsOnceFiresOrderedEventsAndRepeatedOperationsAreSilent() {
        ControlSite().use { site ->
            val plan = site.request.plan {
                select("#size", "")
                select("#size", "XL \"blue\"")
                select("#size", "XL \"blue\"")
                select("#size", "")
                uncheck("#delivery")
                check("#delivery")
                check("#delivery")
                uncheck("#delivery")
                uncheck("#delivery")
                check("#gift")
                waitForText("#shadow", "true")
            }
            browser.render(plan).htmlDocument {
                val expected = """size:input:XL "blue"|size:change:XL "blue"|size:input:|size:change:|""" +
                    "delivery:click:true|delivery:input:true|delivery:change:true|" +
                    "delivery:click:false|delivery:input:false|delivery:change:false|"
                expectThat(findSingle("#events").text).isEqualTo(expected)
                expectThat(findSingle("#trusted").text).isEqualTo("")
                expectThat(findSingle("#shadow").text).isEqualTo("true")
            }
        }
    }

    @Test
    suspend fun revealsALazyListAndOpensAMenuWithATrustedPointerWithoutClicking() {
        ControlSite().use { site ->
            val plan = site.request.plan {
                waitForCount("li", 0)
                scrollTo("#more")
                waitForCount("li", 1)
                hover("#menu")
                waitForText("#details", "Open")
            }
            browser.render(plan).htmlDocument {
                expectThat(findSingle("li").text).isEqualTo("Additional option")
                expectThat(findSingle("#details").text).isEqualTo("Open")
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["S", "M", "L", "private"])
    fun refusesDisabledAmbiguousAndMissingOptions(value: String) {
        val reason = when (value) {
            "S", "M" -> "disabled"
            "L" -> "duplicate option"
            else -> "missing option"
        }
        reject("control.select@1", reason) { select("#size", value) }
    }

    @Test
    fun rejectsWrongTypesDisabledControlsAndCancelledChanges() {
        reject("control.select@1", "expected a single select") { select("#multiple", "L") }
        reject("control.select@1", "expected a single select") { select("#delivery", "private") }
        reject("control.select@1", "disabled") { select("#sizes", "XL") }
        reject("control.check@1", "expected a checkbox") { check("#radio") }
        reject("control.uncheck@1", "expected a checkbox") { uncheck("#size") }
        reject("control.check@1", "disabled") { check("#inactive") }
        reject("control.check@1", "state rejected") { check("#blocked") }
        reject("control.scrollTo@1", "no layout box") { scrollTo("#hidden") }
    }

    @Test
    fun rejectsAChangeWhenTheHandlerReplacesTheCheckbox() {
        reject("control.check@1", "state rejected") { check("#newDelivery") }
    }

    @ParameterizedTest
    @ValueSource(strings = ["#newSize", "#newOptions"])
    fun rejectsASelectionOnAReplacedSelectOrOption(selector: String) {
        reject("control.select@1", "state rejected") { select(selector, "XL") }
    }

    @Test
    fun invalidSelectorsDoNotLeakTheSelectorOrTheOptionValue() {
        ControlSite().use { site ->
            val plan = site.request.plan { select("[!private]", "secret") }
            expectThrows<BrowserFailure> { browser.render(plan) }
                .message.isEqualTo("CDP could not perform step 1 (control.select@1)")
        }
    }

    @Test
    fun missingTargetsUseTheRequestDeadlineWithoutReportingTheSelector() {
        ControlSite().use { site ->
            val plan = site.request.copy(timeout = 2.seconds).plan {
                waitFor("#size")
                hover("#private")
            }
            expectThrows<BrowserTimeout> { browser.render(plan) }
                .message.isEqualTo("CDP timed out at step 2 (control.hover@1)")
        }
    }

    private fun reject(id: String, reason: String, control: BrowserPlanBuilder.() -> Unit) {
        ControlSite().use { site ->
            val plan = site.request.plan { waitFor("#size"); control() }
            expectThrows<BrowserFailure> { browser.render(plan) }
                .message.isEqualTo("CDP rejected step 2 ($id): $reason")
        }
    }
}

private class ControlSite : AutoCloseable {
    private val html = checkNotNull(javaClass.getResourceAsStream("/browser-controls.html")).use { it.readBytes() }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    val request = BrowserRequest("http://127.0.0.1:${server.address.port}/", timeout = 8.seconds)

    init {
        server.createContext("/") { exchange ->
            exchange.use {
                exchange.responseHeaders.add("Content-Type", "text/html")
                exchange.sendResponseHeaders(200, html.size.toLong())
                exchange.responseBody.write(html)
            }
        }
        server.start()
    }

    override fun close() = server.stop(0)
}
