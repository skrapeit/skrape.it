package it.skrape.verification

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectCatching
import strikt.api.expectThrows
import strikt.assertions.contains
import strikt.assertions.isFailure
import strikt.assertions.isNotNull
import strikt.assertions.isSuccess
import strikt.assertions.message
import java.io.File

internal class ConsumerResultsTest {
    @Test
    fun `a missing suite and a partially executed suite both fail`(@TempDir reports: File) {
        expectCatching { verifyReports(reports, 1) }.isFailure()
        reports.resolve("TEST-first.xml").writeText("""<testsuite tests="1"/>""")
        expectCatching { verifyReports(reports, 2) }.isFailure()
        reports.resolve("TEST-second.xml").writeText("""<testsuite tests="1"/>""")
        expectCatching { verifyReports(reports, 2) }.isSuccess()
    }

    @Test
    fun `extra tests cannot hide a missing required case`(@TempDir reports: File) {
        val required = setOf("it.skrape.consumer.PublishedDomTest.renders")
        val report = reports.resolve("TEST-consumer.xml")
        report.writeText(
            """
            <testsuite tests="2">
                <testcase classname="it.skrape.consumer.PublishedDomTest" name="unrelated()[jvm]"/>
                <testcase classname="other.PublishedDomTest" name="renders()[jvm]"/>
            </testsuite>
            """.trimIndent(),
        )
        expectCatching { verifyReports(reports, 2, required) }.isFailure()
        report.writeText(report.readText().replace("unrelated", "renders"))
        expectCatching { verifyReports(reports, 2, required) }.isSuccess()
    }

    @Test
    fun `every consumer checks DOM and its own platform contract`(@TempDir reports: File) {
        val htmlFetch = "PublishedHttpJsTest.fetchesHtmlFromTheTestServerAndResolvesRelativeLinks"
        val proxy = "PublishedAndroidProxyTest.authenticatesPerRequestThroughThePublishedAndroidVariant"
        val contracts = mapOf(
            "jvmTest" to "PublishedBrowserTest.rendersWithTheBundledWorker",
            "testAndroidHostTest" to proxy,
            "iosSimulatorArm64Test" to "PublishedHttpIosTest.rejectsAnUnsupportedProxyBeforeFetching",
            "jsNodeTest" to htmlFetch,
            "jsBrowserTest" to htmlFetch,
        )
        for ((task, contract) in contracts) {
            val directory = reports.resolve(task).apply { mkdir() }
            directory.resolve("TEST-other.xml").writeText(
                """<testsuite tests="1"><testcase classname="Other" name="unrelated"/></testsuite>""",
            )
            val missing = expectThrows<IllegalStateException> { verifyConsumer(directory, 1) }.message.isNotNull()
            missing
                .contains("it.skrape.consumer.PublishedDomTest.rendersWithAnInjectedTransportAndRenderer")
                .contains("it.skrape.consumer.$contract")
            if (task == "jvmTest") {
                missing.contains(
                    "it.skrape.consumer.PublishedOfferWorkflowTest.selectsAVariantOnceAndRechecksItsPublicPageOffline",
                )
            }
        }
    }

    @Test
    fun `unrelated cases cannot replace standalone parser contracts`(@TempDir reports: File) {
        reports.resolve("TEST-parser.xml").writeText(
            """
            <testsuite tests="4">
                <testcase classname="it.skrape.consumer.ParserTest" name="parsesWithoutTheHttpOrBrowserModules"/>
                <testcase classname="it.skrape.consumer.ParserTest" name="selectsRowsAfterRecoveringAnIncompleteTable"/>
                <testcase classname="it.skrape.consumer.ParserTest" name="unrelated"/>
                <testcase classname="it.skrape.consumer.ParserTest" name="another"/>
            </testsuite>
            """.trimIndent(),
        )
        expectThrows<IllegalStateException> { verifyParser(reports) }.message.isNotNull()
            .contains("it.skrape.consumer.ParserTest.distinguishesRawDomTextFromExplicitBreaks")
            .contains("it.skrape.consumer.PublishedTimetableTest.readsASavedStationBoardWithAnUnannouncedPlatform")
    }

    @Test
    fun `recognizes target prefixes and browser suffixes in test reports`(@TempDir reports: File) {
        val browser = reports.resolve("jsBrowserTest").apply { mkdir() }
        browser.resolve("TEST-browser.xml").writeText(
            """
            <testsuite tests="1">
                <testcase classname="jsBrowserTest.it.skrape.consumer.ParserTest" name="parse[js, browser, Chrome]"/>
            </testsuite>
            """.trimIndent(),
        )
        expectCatching { verifyReports(browser, 1, setOf("it.skrape.consumer.ParserTest.parse")) }.isSuccess()
    }

    @Test
    fun `errors failures and skipped tests each fail a complete suite`(@TempDir reports: File) {
        for (problem in listOf("failures", "errors", "skipped")) {
            reports.resolve("TEST-task.xml").writeText("""<testsuite tests="2" $problem="1"/>""")
            expectCatching { verifyReports(reports, 2) }.isFailure()
        }
    }
}
