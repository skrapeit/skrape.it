package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import it.skrape.selects.html5.article
import it.skrape.selects.html5.p
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SelectionTest {
    private val doc = htmlDocument("<article><p>one</p><p>two</p></article>")

    @Test
    fun optionalLookupsMirrorCollectionOperations() {
        assertEquals("one", doc.findFirstOrNull("p")?.text)
        assertEquals("two", doc.findLastOrNull("p") { text })
        assertNull(doc.findLastOrNull("aside"))
        assertNull(doc.findByIndexOrNull(-1, "p"))
        assertNull(doc.findByIndexOrNull(2, "p") { error("must not run") })
        assertNull(doc.findSingleOrNull("aside"))
        assertNull(doc.findSingleOrNull("p") { error("must not run") })
        assertEquals("article", doc.findSingleOrNull("article")?.tagName)
        assertNull(doc.findSingle("html").parentOrNull)
    }

    @Test
    fun tagAndStringScopesUseTheirEntireSelector() {
        doc.article {
            p {
                assertEquals("one", findFirst().text)
                assertEquals("two", findLastOrNull()?.text)
                assertEquals(listOf("one", "two"), findAll().eachText)
                assertNull(findSingleOrNull())
                assertEquals("two", findByIndexOrNull(1)?.text)
            }
            ".optional" {
                assertTrue(findAll().isEmpty())
                assertNull(findFirstOrNull())
                assertNull(findLastOrNull { text })
                assertNull(findSingleOrNull { text })
            }
        }
        assertEquals("one two", doc.article { findSingle { text } })
    }

    @Test
    fun requiredLookupsReportMissingAndAmbiguousSelectors() {
        val missing = assertFailsWith<ElementNotFoundException> {
            doc.article { ".optional" { findSingle() } }
        }
        assertTrue(missing.message.orEmpty().contains("article .optional"))
        val ambiguous = assertFailsWith<IllegalArgumentException> { doc.article { findSingle("p") } }
        assertTrue(ambiguous.message.orEmpty().contains("article p"))
        assertTrue(ambiguous.message.orEmpty().contains("2"))
        val indexed = assertFailsWith<ElementNotFoundException> { doc.article { findByIndex(3, "p") } }
        val message = indexed.message.orEmpty()
        assertTrue("article p" in message)
        assertTrue("index 3" in message)
        assertTrue("found 2" in message)
        assertFailsWith<ElementNotFoundException> { doc.findLast("aside") }
    }

    @Test
    fun optionalLookupsOnlyHandleAbsentElements() {
        assertFailsWith<IllegalStateException> {
            doc.findFirstOrNull("article") { error("invalid payload") }
        }
        val invalidCss = "article["
        val error = assertFailsWith<InvalidSelectorException> { doc.findFirstOrNull(invalidCss) }
        assertEquals(invalidCss, error.selector)
        assertNotNull(error.cause)
    }

    @Test
    fun missingAndEmptyAttributesAreDistinctAndRespectTheParser() {
        val tags = htmlDocument("""<i title="one"></i><i title=""></i><i></i>""").findAll("i")
        assertEquals("one", tags.first().attribute("TITLE"))
        assertTrue(tags[1].hasAttribute("TITLE"))
        assertEquals("", tags[1].attribute("TITLE"))
        assertFalse(tags.last().hasAttribute("title"))
        assertNull(tags.last().attribute("title"))
        assertEquals(listOf("one", ""), tags.eachAttribute("title"))
        assertEquals(listOf(mapOf("title" to "one"), mapOf("title" to ""), emptyMap()), tags.eachAttribute)

        val xml = xmlDocument("""<Item Name="Rose"/>""").findFirst("Item")
        assertEquals("Rose", xml.attribute("Name"))
        assertNull(xml.attribute("name"))
        assertFalse(xml.hasAttribute("name"))
    }

    @Test
    fun multipleAttributeKeysMatchTheSameElementsAsRawCss() {
        val html = htmlDocument("""<p data-id="1">first</p><p data-id="2" hidden>second</p>""")
        val selected = html.p {
            withAttributeKeys = listOf("data-id", "hidden")
            findSingle().text
        }
        assertEquals("second", selected)
        assertEquals(html.findSingle("p[data-id][hidden]").text, selected)
        val unconstrained = html.p {
            withAttributeKeys = emptyList()
            findAll().size
        }
        assertEquals(2, unconstrained)
    }
}
