package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.selectDescendants
import kotlin.test.Test
import kotlin.test.assertEquals

class SiblingPositionTest {
    @Test
    fun countsOnlyElementsAndRestartsEachTypeForEachParent() {
        val page = htmlDocument(
            "<div>text<b>A</b><!--gap--><i>B</i><b>C</b> text<b>D</b></div>" +
                "<div><i>E</i><b>F</b><!--gap--><i>G</i> text</div>",
        )
        assertEquals(listOf("A", "C", "E", "G"), page.findAll("div > :nth-child(odd)").eachText)
        assertEquals(listOf("C", "F"), page.findAll("div > :nth-last-child(2)").eachText)
        assertEquals(listOf("C", "G"), page.findAll("div > :nth-of-type(2)").eachText)
        assertEquals(listOf("C", "E"), page.findAll("div > :nth-last-of-type(2)").eachText)
        assertEquals(listOf("C", "D", "F"), page.findAll("b:nth-child(n+2):nth-last-of-type(-n+2)").eachText)
    }

    @Test
    fun recomputesPositionsWhenReusingASelectionAfterMutation() {
        val root = Element("div")
        val first = Element("b")
        val next = Element("b")
        root.appendChild(first)
        val last = root.selectDescendants("b:nth-last-of-type(1)")
        assertEquals(first, last.single())
        root.appendChild(next)
        assertEquals(next, last.single())
    }
}
