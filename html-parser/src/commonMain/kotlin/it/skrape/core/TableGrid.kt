@file:MustUseReturnValues

package it.skrape.core

import it.skrape.internal.dom.DomElement
import it.skrape.selects.DocElement

private const val MAX_ROWS = 10_000
private const val MAX_COLUMNS = 256
private const val MAX_CELLS = 100_000

/**
 * Expand a selected table into a rectangular snapshot in document order, including footers.
 * Spans repeat the cell value. A zero rowspan reaches the end of its row group, where positive
 * rowspans are also clipped. Missing or malformed spans and zero colspan count as one.
 * Nested tables contribute text within a cell, never extra rows or columns.
 *
 * The default maxima are 10,000 rows, 256 columns and 100,000 cells. Pass smaller positive
 * limits to reduce them. [maxCells] counts the entire rectangle, including headings and
 * padding. Limits apply to expansion after parsing the document.
 *
 * @throws IllegalArgumentException for a non-table, an invalid or exceeded limit or overlapping cells.
 */
public fun DocElement.tableGrid(
    maxRows: Int = MAX_ROWS,
    maxColumns: Int = MAX_COLUMNS,
    maxCells: Int = MAX_CELLS,
): TableGrid {
    require(tagName == "table") { "Select a table before calling tableGrid()" }
    require(maxRows in 1..MAX_ROWS) { "maxRows must be in 1..$MAX_ROWS" }
    require(maxColumns in 1..MAX_COLUMNS) { "maxColumns must be in 1..$MAX_COLUMNS" }
    require(maxCells in 1..MAX_CELLS) { "maxCells must be in 1..$MAX_CELLS" }

    val sections = element.children
    val source = sections.tableRows(maxRows)
    if (source.isEmpty()) return TableGrid(emptyList(), emptyList())

    // Charge even short rows for the final width. Check every span before allocating the rectangle.
    val widthLimit = minOf(maxColumns, maxCells / source.size)
    val cells = layout(source, widthLimit)
    val headerIndex = when {
        sections.any { it.tagName == "thead" } -> source.indexOfLast { it.group?.tagName == "thead" }
        source.first().group?.tagName == "tfoot" -> -1
        cells.firstRowIsHeader() -> 0
        else -> -1
    }
    return snapshot(source, cells, headerIndex)
}

/**
 * [headers] contains the normalized labels in the last expanded thead row, or the first row
 * if it consists entirely of th cells outside tfoot and there is no thead. An empty thead
 * disables inference. Unlabelled columns have empty names. [rows] excludes the header rows.
 */
public class TableGrid internal constructor(
    public val headers: List<String>,
    public val rows: List<TableRow>,
)

/** [values] holds trimmed whole text, preserving internal line breaks. Blank and absent cells are empty strings. */
public class TableRow internal constructor(
    public val values: List<String>,
    private val columns: Map<String, Int>,
) {
    /** Read a zero-based column. An invalid index throws [IndexOutOfBoundsException]. */
    public operator fun get(index: Int): String = values[index]

    /** Read an exact, case-sensitive heading. Blank, unknown or duplicate names throw [IllegalArgumentException]. */
    public operator fun get(heading: String): String {
        val index = requireNotNull(columns[heading]) { "Unknown table heading '$heading'" }
        require(index >= 0) { "Duplicate table heading '$heading'" }
        return values[index]
    }
}

private class SourceRow(val row: DomElement, val group: DomElement?)
private class Cell(val element: DomElement, val rows: IntRange, val columns: IntRange)

private fun List<DomElement>.tableRows(limit: Int): List<SourceRow> = buildList {
    fun addRow(row: DomElement, group: DomElement?) {
        require(size < limit) { "Table exceeds $limit rows" }
        add(SourceRow(row, group))
    }
    for (child in this@tableRows) {
        when (child.tagName) {
            "tr" -> addRow(child, null)
            "thead", "tbody", "tfoot" -> for (row in child.children) {
                if (row.tagName == "tr") addRow(row, child)
            }
        }
    }
}

private fun layout(rows: List<SourceRow>, widthLimit: Int): List<Cell> = buildList {
    val occupiedUntil = IntArray(widthLimit)
    var groupEnd = 0
    for (y in rows.indices) {
        val source = rows[y]
        while (groupEnd < rows.size && rows[groupEnd].group === source.group) groupEnd++
        var x = 0
        for (cell in source.row.children) {
            if (cell.tagName != "td" && cell.tagName != "th") continue
            while (x < widthLimit && occupiedUntil[x] > y) x++
            val width = cell.span("colspan").coerceAtLeast(1)
            require(width <= widthLimit - x) { "Table exceeds its column or cell limit at row $y" }
            val height = cell.span("rowspan")
            val bottom = if (height == 0) groupEnd else y + minOf(height, groupEnd - y)
            val columns = x until x + width
            for (column in columns) {
                require(occupiedUntil[column] <= y) { "Overlapping spans at row $y, column $column" }
                occupiedUntil[column] = bottom
            }
            add(Cell(cell, y until bottom, columns))
            x += width
        }
    }
}

// Saturate oversized decimal values so a very wide numeric span cannot wrap or fall back to one.
private fun DomElement.span(name: String): Int {
    val raw = attribute(name)?.trim().orEmpty()
    if (raw.isEmpty() || raw.any { it !in '0'..'9' }) return 1
    return raw.toIntOrNull() ?: Int.MAX_VALUE
}

private fun List<Cell>.firstRowIsHeader(): Boolean {
    val first = takeWhile { it.rows.first == 0 }
    return first.isNotEmpty() && first.all { it.element.tagName == "th" }
}

private fun snapshot(source: List<SourceRow>, cells: List<Cell>, headerIndex: Int): TableGrid {
    val width = cells.maxOfOrNull { it.columns.last + 1 } ?: 0
    val grid = Array(source.size) { Array(width) { "" } }
    for (cell in cells) {
        val text = cell.element.wholeText.trim()
        for (row in cell.rows) {
            val value = if (row == headerIndex) cell.element.text else text
            for (column in cell.columns) grid[row][column] = value
        }
    }
    val headers = buildList { repeat(width) { add(grid.getOrNull(headerIndex)?.get(it).orEmpty()) } }
    val columns = buildMap {
        headers.forEachIndexed { index, name ->
            if (name.isNotBlank()) put(name, if (name in this) -1 else index)
        }
    }
    val rows = buildList {
        source.forEachIndexed { index, row ->
            if (row.group?.tagName != "thead" && index != headerIndex) {
                add(TableRow(buildList { addAll(grid[index]) }, columns))
            }
        }
    }
    return TableGrid(headers, rows)
}
