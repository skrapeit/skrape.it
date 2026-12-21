package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.selects.eachText
import kotlin.test.Test
import kotlin.test.assertEquals

class ParserTest {
    @Test
    fun parsesWithoutTheHttpOrBrowserModules() {
        assertEquals("A & B", linkText("<a href='/'>A &amp; B"))
        assertEquals("Pear", productName("<Product>Pear</Product>"))
    }

    @Test
    fun selectsRowsAfterRecoveringAnIncompleteTable() {
        val page = htmlDocument("<table>loose<tr><td>first<tr><td>second<tr><td>third")
        val table = page.findSingle("table")
        val rows = table.findSingle("tbody")

        assertEquals("first second third", table.text)
        assertEquals(listOf("second", "third"), rows.findAll("tr + tr > td").eachText)
        assertEquals(listOf("first", "third"), rows.findAll("tr:nth-child(2n + 1) > td").eachText)
    }
}
