import java.io.File
import kotlin.math.roundToInt
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.contains

class GuideTest {
    @Test
    fun firstKotlinAndShellExamplesMatchTheReadme() {
        val readme = File("README.md").readText()
        val guide = File("docs/2.0/first-value.md").readText()
        for (language in listOf("kotlin", "sh")) {
            val block = Regex("```$language\\r?\\n([\\s\\S]*?)\\r?\\n```")
            val sample = requireNotNull(block.find(guide)).groupValues[1]
            val introduction = requireNotNull(block.find(readme)).groupValues[1]
            expectThat(introduction.replace("\r\n", "\n")).contains(sample.replace("\r\n", "\n"))
        }
    }

    @Test
    fun guideReportsBothLatencyRangesForEachEngine() {
        val guide = File("docs/2.0/performance.md").readText().replace(",", "")
        val measurements = File("examples/browser-poc/browser-comparison-runs.csv").readLines()
        val columns = measurements.first().split(',')
        val rows = measurements.drop(1).map { columns.zip(it.split(',')).toMap() }
        val names = mapOf("dom" to "domBrowser", "chromium" to "Chromium Headless Shell", "blood" to "Blood Browser")
        val attempts = rows.sumOf { it.getValue("measuredPasses").toInt() + it.getValue("measuredFailures").toInt() }
        expectThat(guide).contains("$attempts measured attempts")
        for ((engine, label) in names) {
            val runs = rows.filter { it.getValue("engine") == engine }
            fun range(column: String): String {
                val times = runs.map { it.getValue(column).toDouble().roundToInt() }
                return "${times.min()}–${times.max()} ms"
            }
            val row = guide.lineSequence().single { it.startsWith("| $label") }
            expectThat(row).contains("| ${range("todoP50Ms")} | ${range("todoP95Ms")} |")
        }
    }
}
