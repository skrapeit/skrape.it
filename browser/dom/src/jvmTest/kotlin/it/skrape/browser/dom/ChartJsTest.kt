package it.skrape.browser.dom

import it.skrape.browser.htmlDocument
import it.skrape.matchers.toBe
import strikt.assertions.isEqualTo
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import strikt.api.expectThat

@Tag("dom-runtime")
internal class ChartJsTest {
    private suspend fun render(name: String) = LocalPage().visit(
        checkNotNull(ChartJsTest::class.java.getResource("/charts/$name.html")).readText(),
        "/chart.js" to fixtureScript("chartJs.script"),
    )

    @Test
    fun chartJsDrawsAndUpdatesThreeBars() = runBlocking<Unit> {
        val series = render("chart-update").htmlDocument { findSingle("canvas").dataAttributes }
        expectThat(series).isEqualTo(
            mapOf(
                "data-version" to "4.5.1", "data-bars" to "3",
                "data-before" to "52,103,171,255", "data-alpha" to "0",
            ),
        )
    }

    @Test
    fun chartJsDrawsTitlesAxesBarsAndStraightAndCurvedLines() = runBlocking<Unit> {
        val charts = render("chart-shapes").htmlDocument { findAll("output") }
        expectThat(charts.map { it.attribute("data-shape") }).isEqualTo(listOf("bar", "line", "curve"))
        for (chart in charts) {
            chart.attribute("data-labels") toBe "Jan,Feb,Mar"
            chart.attribute("data-legend") toBe "Visits"
        }
    }
}
