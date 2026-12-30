package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.core.tableGrid
import kotlin.test.Test
import kotlin.test.assertEquals

class PublishedTimetableTest {
    private data class Departure(val line: String, val time: String, val destination: String, val platform: String?)

    @Test
    fun readsASavedStationBoardWithAnUnannouncedPlatform() {
        val savedBoard = """
            <table id="departures">
              <thead><tr><th>Line</th><th>Time</th><th>Destination</th><th>Platform</th></tr></thead>
              <tbody>
                <tr><th rowspan="0">R7</th><td>07:40</td><td>Harbour &amp; Ferry</td><td>2</td></tr>
                <tr><td>08:10</td><td>Harbour &amp; Ferry</td></tr>
              </tbody>
              <tbody>
                <tr><th>S2</th><td>08:15</td><td>Airport</td><td>1</td></tr>
              </tbody>
            </table>
        """.trimIndent()

        val grid = htmlDocument(savedBoard).findSingle("table#departures")
            .tableGrid(maxRows = 4, maxColumns = 4, maxCells = 16)
        val departures = grid.rows.map { row ->
            Departure(row["Line"], row["Time"], row["Destination"], row["Platform"].takeIf(String::isNotBlank))
        }

        assertEquals(
            listOf(
                Departure("R7", "07:40", "Harbour & Ferry", "2"),
                Departure("R7", "08:10", "Harbour & Ferry", null),
                Departure("S2", "08:15", "Airport", "1"),
            ),
            departures,
        )
    }
}
