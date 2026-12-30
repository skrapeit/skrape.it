package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.TextNode
import it.skrape.internal.parser.nodes.remove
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
    fun anActiveTraversalSeesAppendedSiblings() {
        val root = Element("div")
        val first = Element("b")
        val second = Element("b")
        root.appendChild(first)
        val all = root.selectDescendants("b:nth-child(n)").iterator()
        assertEquals(first, all.next())
        root.appendChild(second)
        assertEquals(second, all.next())
        val third = Element("b")
        root.appendChild(third)
        assertEquals(third, all.next())
    }

    @Test
    fun replacingTextWithAnElementInvalidatesTypeRanksEvenAtTheSameSize() {
        val root = Element("div")
        val first = Element("b")
        root.appendChild(first)
        val last = Element("b")
        val text = TextNode("gap")
        root.appendChild(text)
        root.appendChild(last)
        val odd = root.selectDescendants("b:nth-of-type(odd)").iterator()
        assertEquals(first, odd.next())
        text.remove()
        val replacement = Element("b")
        root.appendChild(replacement)
        assertEquals(replacement, odd.next())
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
