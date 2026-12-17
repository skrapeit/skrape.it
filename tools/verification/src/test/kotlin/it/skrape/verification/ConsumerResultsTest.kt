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
    fun `errors failures and skipped tests each fail a complete suite`(@TempDir reports: File) {
        for (problem in listOf("failures", "errors", "skipped")) {
            reports.resolve("TEST-task.xml").writeText("""<testsuite tests="2" $problem="1"/>""")
            expectCatching { verifyReports(reports, 2) }.isFailure()
        }
    }
}
