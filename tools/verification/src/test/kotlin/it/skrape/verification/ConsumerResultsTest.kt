package it.skrape.verification

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectCatching
import strikt.assertions.isFailure
import strikt.assertions.isSuccess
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
