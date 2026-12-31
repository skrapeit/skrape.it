import java.io.File
import java.nio.file.Files
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import strikt.api.expectThat
import strikt.assertions.*

class ReportsTest {
    @TempDir lateinit var root: File

    @Test
    fun checksIncomingLinksAnchorsAndCheckoutBoundaries() {
        val page = root.resolve("notes.md")
        page.writeText("[link](a%20b.md#test-first)\n```\n[fake](absent)\n```\n[remote]: https://example.org")
        fun check() = Links(root).check(page)
        assertThrows<IllegalArgumentException> { check() }
        val target = root.resolve("a b.md")
        target.writeText("# Other")
        assertThrows<IllegalArgumentException> { check() }
        target.writeText("# `Test` first!")
        check()
        target.delete()
        assertThrows<IllegalArgumentException> { check() }
        Files.createSymbolicLink(target.toPath(), root.parentFile.resolve("outside.md").toPath())
        assertThrows<IllegalArgumentException> { check() }
    }

    private fun tables(names: List<String>, legacy: Boolean = false) {
        root.resolve("browser-comparison.csv").printWriter().use { out ->
            out.println(caseFields(names).joinToString(","))
            for (engine in engines) for (case in cases) {
                val count = names.size
                val columns = List(count) { 30 } + List(count - 1) { 1 } + listOf(2, 100) +
                    List(count) { 4 } + 0 + List(count * 2) { 0 } + List(count * 3) { 1 }
                out.println("$engine,$case,${outcome(engine, case)},30," + columns.joinToString(","))
            }
        }
        if (legacy) return
        val header = File("examples/browser-poc/browser-comparison-runs.csv").useLines { it.first() }
        root.resolve("browser-comparison-runs.csv").printWriter().use { out ->
            out.println(header)
            for ((i, name) in names.withIndex()) for (engine in engines) {
                val timeouts = if (engine == "dom") 0 else 30
                val start = "2026-12-29T12:00:${i.toString().padStart(2, '0')}Z"
                out.println("$name,$engine,1,2,pass,20,0,600,0,$timeouts,${30 - timeouts},0,0,390,390,1,2,12,4,$start,${i.toString().padStart(64, '0')}")
            }
        }
    }

    @Test
    fun verifiesAllSeriesAndTheOriginalThreeSeriesTable() {
        val reports = ComparisonTables(root)
        tables(series(5).take(3), legacy = true)
        expectThat(reports.check().size).isEqualTo(60)
        for (size in listOf(5, 6, 7, 27)) {
            tables(series(size))
            expectThat(reports.check().size).isEqualTo(60)
        }
        for (invalid in listOf(series(5).take(4), series(27) + "repeatAA", series(5) + "repeatF")) {
            tables(invalid)
            assertThrows<IllegalArgumentException> { reports.check() }
        }
        tables(series(7))
        val table = root.resolve("browser-comparison.csv")
        table.writeText(table.readText().replaceFirst(",30,30,30,30,30,30,30,30,", ",30,30,30,30,30,30,30,29,"))
        assertThrows<IllegalArgumentException> { reports.check() }
    }

    @Test
    fun rejectsMissingRepeatedAndInconsistentRuns() {
        tables(series(7))
        val file = root.resolve("browser-comparison-runs.csv")
        val rows = file.readLines()
        for (invalid in listOf(
            rows.dropLast(1), rows.dropLast(3), rows + rows.last(),
            rows.map { it.replace(",0,30,0,0,390", ",0,0,0,0,390") },
            rows.map { it.replace("0".repeat(63) + "6", "0".repeat(64)) },
            rows.dropLast(1) + rows.last().replace("0".repeat(63), "f".repeat(63)),
        )) {
            file.writeText(invalid.joinToString("\n"))
            assertThrows<IllegalArgumentException> { ComparisonTables(root).check() }
        }
    }
}
