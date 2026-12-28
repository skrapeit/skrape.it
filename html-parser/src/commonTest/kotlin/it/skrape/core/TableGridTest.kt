package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class TableGridTest {
    @Test
    fun mapsTimetableUnderGroupedHeadings() {
        val schedule = table("""
            <thead>
              <tr><th rowspan="2">Day<th colspan="2">Show
              <tr><th>Starts  <em>at</em><th>Price
            </thead>
            <tbody>
              <tr><td rowspan="0">Mon<td>10:00<td>5
              <tr><td>12:00<td>8
            </tbody>
            <tbody><tr><td>Tue<td>11:00<td>4</tbody>
        """).tableGrid()

        data class Show(val day: String, val time: String, val price: Int)

        assertEquals(listOf("Day", "Starts at", "Price"), schedule.headers)
        val shows = schedule.rows.map { Show(it["Day"], it["Starts at"], it["Price"].toInt()) }
        assertEquals(listOf(Show("Mon", "10:00", 5), Show("Mon", "12:00", 8), Show("Tue", "11:00", 4)), shows)
    }

    @Test
    fun preservesTiedRanksAndPadsShortRows() {
        val ranking = table("""
            <tr><th>Rank<th>Name<th>Score
            <tr><th rowspan="2">1<td>Ada<td>42
            <tr><td>Grace<td>42
            <tr><th>3<td>Lin
            <tfoot><tr><td colspan="2">Players<td>3
        """).tableGrid()
        assertEquals(listOf("Rank", "Name", "Score"), ranking.headers)
        assertEquals("1", ranking.rows[1][0])
        assertEquals("Grace", ranking.rows[1]["Name"])
        assertEquals("", ranking.rows[2]["Score"])
        assertEquals(listOf("Players", "Players", "3"), ranking.rows.last().values)
    }

    @Test
    fun retainsBlankCellsLineBreaksAndNestedTextWithoutExpandingInnerRows() {
        val outer = table("<tr><td> A<br>B <td><td><table><tr><td>x<td>y</table><td>&amp;")
        val grid = outer.tableGrid()
        assertEquals(listOf("", "", "", ""), grid.headers)
        assertEquals(listOf("A\nB", "", "xy", "&"), grid.rows.single().values)
        assertEquals(listOf("x", "y"), outer.findSingle("table").tableGrid().rows.single().values)
    }

    @Test
    fun rejectsAmbiguousOrUnknownHeadingsWhilePreservingIndexes() {
        val grid = table("<tr><th colspan=2>Price<th> <th>Tax<tr><td>5<td>6<td>7<td>8").tableGrid()
        val row = grid.rows.single()
        assertEquals(listOf("Price", "Price", "", "Tax"), grid.headers)
        assertEquals("6", row[1])
        assertEquals("8", row["Tax"])
        for (invalid in listOf("Price", "", " ", "tax", "Missing")) {
            assertFailsWith<IllegalArgumentException> { row[invalid] }
        }
        assertFailsWith<IndexOutOfBoundsException> { row[4] }
        assertFailsWith<IndexOutOfBoundsException> { row[-1] }
    }

    @Test
    fun clipsRowSpansAtSectionBoundariesAndSkipsOccupiedColumns() {
        val grid = table("""
            <tbody><tr><td>A<td rowspan=99999999999999999999 colspan=2>B<td>C
            <tr><td>D<td>E</tbody>
            <tbody><tr><td>F<td>G</tbody>
        """).tableGrid()
        assertEquals(listOf("A", "B", "B", "C"), grid.rows[0].values)
        assertEquals(listOf("D", "B", "B", "E"), grid.rows[1].values)
        assertEquals(listOf("F", "G", "", ""), grid.rows[2].values)
    }

    @Test
    fun treatsMalformedSpansAndZeroColspanAsOne() {
        val grid = table("""
            <tr><td colspan="-4">A<td rowspan="2x">B<td colspan="0">C<td colspan="">D
            <tr><td colspan=" 02 ">E<td rowspan="-1">F<td colspan="1.5">G
        """).tableGrid()
        assertEquals(listOf("A", "B", "C", "D"), grid.rows.first().values)
        assertEquals(listOf("E", "E", "F", "G"), grid.rows.last().values)
    }

    @Test
    fun rejectsCellsThatWouldOverwriteAnEarlierSpan() {
        val broken = table("<tr><td>A<td rowspan=2>B<tr><td colspan=2>C")
        assertFailsWith<IllegalArgumentException> { broken.tableGrid() }
    }

    @Test
    fun checksRectangularCostIncludingHeadersPaddingAndSpans() {
        val page = table("<tr><th>A<tr><td colspan=3>B<tr>")
        val grid = page.tableGrid(maxRows = 3, maxColumns = 3, maxCells = 9)
        assertEquals(listOf("A", "", ""), grid.headers)
        assertEquals(listOf("", "", ""), grid.rows.last().values)
        assertFailsWith<IllegalArgumentException> { page.tableGrid(maxCells = 8) }
        assertFailsWith<IllegalArgumentException> { page.tableGrid(maxRows = 2) }
        assertFailsWith<IllegalArgumentException> { page.tableGrid(maxColumns = 2) }
        val huge = table("<tr><td colspan=999999999999999999999>B")
        assertFailsWith<IllegalArgumentException> { huge.tableGrid() }
        val shifted = table("<tr><td rowspan=2>A<tr><td colspan=2>B")
        assertFailsWith<IllegalArgumentException> { shifted.tableGrid(maxColumns = 2) }
    }

    @Test
    fun keepsRowHeadersAndEmptyRowsWhenThereAreNoColumnHeadings() {
        val grid = table("<tr><th>One<td>1<tr><th>Two<td>2<tr>").tableGrid()
        assertEquals(listOf("", ""), grid.headers)
        assertEquals(listOf("One", "1"), grid.rows.first().values)
        assertEquals(listOf("", ""), grid.rows.last().values)
        assertFailsWith<IllegalArgumentException> { grid.rows.first()["One"] }
    }

    @Test
    fun keepsDataAfterAnExplicitEmptyHead() {
        val grid = table("<thead></thead><tbody><tr><th>Hall A</th></tr></tbody>").tableGrid()
        assertEquals(listOf(""), grid.headers)
        assertEquals("Hall A", grid.rows.single()[0])
    }

    @Test
    fun keepsAnAllHeadingFooterAsData() {
        val grid = table("<tfoot><tr><th>Total</th></tr></tfoot>").tableGrid()
        assertEquals(listOf(""), grid.headers)
        assertEquals("Total", grid.rows.single()[0])
    }

    @Test
    fun handlesHeaderOnlyAndEmptyRowsWithoutInventingAColumn() {
        val header = table("<thead><tr><td>First<td>Last</thead>").tableGrid()
        assertEquals(listOf("First", "Last"), header.headers)
        assertEquals(emptyList(), header.rows)
        val empty = table("<tr><tr>").tableGrid(maxCells = 1)
        assertEquals(emptyList(), empty.headers)
        assertEquals(listOf(emptyList<String>(), emptyList()), empty.rows.map { it.values })
    }

    @Test
    fun checksSelectionAndBoundsEvenForAnEmptyTable() {
        val empty = table("")
        val grid = empty.tableGrid()
        assertEquals(emptyList(), grid.headers)
        assertEquals(emptyList(), grid.rows)
        assertFailsWith<IllegalArgumentException> { empty.tableGrid(maxRows = 0) }
        assertFailsWith<IllegalArgumentException> { empty.tableGrid(maxColumns = -1) }
        assertFailsWith<IllegalArgumentException> { empty.tableGrid(maxCells = 100_001) }
        assertFailsWith<IllegalArgumentException> { empty.tableGrid(maxRows = 10_001) }
        assertFailsWith<IllegalArgumentException> { empty.tableGrid(maxColumns = 257) }
        val div = htmlDocument("<div></div>").findSingle("div")
        assertFailsWith<IllegalArgumentException> { div.tableGrid() }
    }

    private fun table(rows: String) = htmlDocument("<table>$rows</table>").findFirst("table")
}
