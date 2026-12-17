package it.skrape.core

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ParserStorageTest {
    @Test
    fun readingSingleChildLinksPreservesTextNormalization() {
        val page = htmlDocument("<p><a>plain</a><a>A&nbsp;  B</a><a>soft&shy;word</a><a>𝄞</a></p>")
        val links = page.findAll("a")
        assertEquals(listOf("plain", "A B", "softword", "𝄞"), links.map { it.text })
        assertEquals("plainA Bsoftword𝄞", page.findFirst("p").text)
        assertEquals("A\u00a0  B", links[1].wholeText)
    }

    @Test
    fun keepsDistinctStringsWhenShortValuesShareACacheSlot() {
        // Equal lengths and first, middle and last characters collide in the sampled cache.
        val values = listOf("axcde", "aycfe", "axcde", "a", "ä", "abcdefghijkl", "abcdefghijklm", "äöü", "äöÜ")
        val markup = values.joinToString("") { """<p data-value="$it">$it</p>""" }
        val paragraphs = htmlDocument(markup).findAll("p")

        assertEquals(values, paragraphs.map { it.text })
        assertEquals(values, paragraphs.map { it.attribute("data-value") })
    }

    @Test
    fun preservesOrderAndFirstHtmlValueAfterGrowingAndRemovingDuplicates() {
        val extra = (0..32).joinToString(" ") { """data-$it="$it" """ }
        val tag = """<input TYPE="text" type="number" disabled data-empty="" $extra TYPE="hidden" name="last">"""
        val input = htmlDocument(tag).findFirst("input")
        val expected = listOf("type", "disabled", "data-empty") + (0..32).map { "data-$it" } + "name"

        assertEquals(expected, input.attributeKeys)
        assertEquals("text", input.attribute("type"))
        assertEquals("", input.attribute("disabled"))
        assertEquals("", input.attribute("data-empty"))
        assertNull(input.attribute("missing"))
        assertEquals("last", input.attribute("name"))
        for (index in 0..32) assertEquals(index.toString(), input.attribute("data-$index"))
    }

    @Test
    fun repairsSiblingIndicesAfterMovingChildrenWithinAndBetweenParents() {
        val root = Element("main")
        val nodes = List(40) { Element("p").also(root::appendChild) }
        val destination = Element("aside")
        destination.appendChild(nodes.first())
        nodes.last().before(nodes[1])
        nodes[2].before(nodes.last())
        val expected = listOf(nodes.last()) + nodes.subList(2, nodes.lastIndex) + nodes[1]
        assertEquals(expected, root.childNodes)
        for ((index, node) in expected.withIndex()) {
            assertEquals(index, node.siblingIndex())
            assertEquals(expected.getOrNull(index - 1), node.previousSibling())
            assertEquals(expected.getOrNull(index + 1), node.nextSibling())
        }
        assertEquals(destination, nodes.first().parent())
        assertNull(nodes.first().nextSibling())
    }

    @Test
    fun restoresXmlNamespacesBetweenSiblingsAndAfterFragments() {
        val parser = Parser.xmlParser()
        val document = parser.parseInput(
            """<r xmlns:p="outer"><a xmlns:p="inner"><p:item/></a><p:item/></r>""",
            "",
        )
        val items = document.select("p|item")
        assertEquals(listOf("inner", "outer"), items.map { it.tag.namespace })
        val context = items.first()
        val nodes = parser.parseFragmentInput("""<p:x xmlns:p="local"/><p:y/>""", context, "")
        assertEquals(listOf("local", "inner"), nodes.map { (it as Element).tag.namespace })
        assertEquals(Parser.NAMESPACE_XML, parser.parseInput("<p:z/>", "").children().single().tag.namespace)
    }

    @Test
    fun preservesXmlAttributeCaseAfterCompactingDuplicateKeys() {
        val item = xmlDocument("""<item Id="1" id="2" Id="ignored" name="first" name="second" flag=""/>""")
            .findFirst("item")

        assertEquals(listOf("Id", "id", "name", "flag"), item.attributeKeys)
        assertEquals(listOf("1", "2", "first", ""), item.attributeValues)
    }
}
