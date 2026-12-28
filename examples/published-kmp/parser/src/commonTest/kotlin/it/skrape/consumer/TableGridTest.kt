package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.core.tableGrid
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TableGridTest {
    private data class Stop(val day: String, val venue: String)

    private val timetable = """
        <table>
          <thead><tr><th>Day</th><th>Venue</th></tr></thead>
          <tbody>
            <tr><td rowspan="2">Friday</td><td>Hall A</td></tr>
            <tr><td>Hall "B", East<br>Level 2</td></tr>
          </tbody>
        </table>
    """.trimIndent()

    private fun timetableGrid() = htmlDocument(timetable).findSingle("table")
        .tableGrid(maxRows = 3, maxColumns = 2, maxCells = 6)

    @Test
    fun mapsBothVenuesToTheDaySharedAcrossRows() {
        val grid = timetableGrid()
        val stops = grid.rows.map { Stop(it["Day"], it["Venue"]) }

        assertEquals(listOf("Day", "Venue"), grid.headers)
        assertEquals("Friday", grid.rows.last()[0])
        assertEquals(listOf(Stop("Friday", "Hall A"), Stop("Friday", "Hall \"B\", East\nLevel 2")), stops)
    }

    @Test
    fun quotesEveryCsvFieldAndPreservesBreaksInsideVenues() {
        val grid = timetableGrid()
        val records = listOf(grid.headers) + grid.rows.map { it.values }

        assertEquals(
            "\"Day\",\"Venue\"\r\n" +
                "\"Friday\",\"Hall A\"\r\n" +
                "\"Friday\",\"Hall \"\"B\"\", East\nLevel 2\"\r\n",
            csv(records),
        )
    }

    @Test
    fun rejectsFormulaMarkersInUntrustedHeadersAndValues() {
        val fields = listOf(
            "=1", "+1", "-1", "@text", " \t=1", "\r\n+1", "\u0001-1", "\u00A0@text", "\uFEFF＝1", "\u200B+1",
        )
        for (field in fields) {
            assertFailsWith<IllegalArgumentException> { csv(listOf(listOf("Day", field))) }
            assertFailsWith<IllegalArgumentException> {
                csv(listOf(listOf("Day", "Venue"), listOf("Friday", field)))
            }
        }
    }

    private fun csv(records: List<List<String>>) = records.joinToString("\r\n", postfix = "\r\n") { fields ->
        fields.joinToString(",", transform = ::csvField)
    }

    private fun csvField(value: String): String {
        val first = value.firstOrNull {
            !it.isWhitespace() && !it.isISOControl() && it.category != CharCategory.FORMAT
        }
        require(first == null || first !in "=+-@＝＋－＠") { "Possible spreadsheet formula" }
        return "\"${value.replace("\"", "\"\"")}\""
    }
}
