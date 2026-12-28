package it.skrape.core

import it.skrape.internal.dom.DocumentFormat
import it.skrape.internal.dom.DocumentParser
import it.skrape.internal.dom.DomDocument
import it.skrape.internal.dom.DomElement
import it.skrape.internal.dom.SelectorParseException
import it.skrape.selects.*
import it.skrape.selects.html5.a
import it.skrape.selects.html5.main
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class DocumentParserTest {
    @Test
    fun visitsMixedChildrenOnceInParsedOrderWithoutDescending() {
        val html = "<p> A &amp; <b>bold</b><!-- note --> B<br>end<script>secret</script>"
        val paragraph = htmlDocument(html).findSingle("p")
        val events = mutableListOf<String>()
        paragraph.forEachChildNode(
            onText = { events += it },
            onElement = { child ->
                events += child.tagName
                if (child.tagName == "script") child.forEachChildNode({ events += it }, { error("unexpected element") })
            },
        )
        assertEquals(listOf(" A & ", "b", " B", "br", "end", "script"), events)
    }

    @Test
    fun eachEntryPointPassesTheOriginalInputAndModeExactlyOnce() {
        val formats = mutableListOf<DocumentFormat>()
        val parser = DocumentParser { input, baseUri, format ->
            assertEquals("unparsed", input)
            assertEquals("https://example.org/", baseUri)
            formats += format
            page()
        }
        val uri = "https://example.org/"
        assertEquals("Fixture", parser.html("unparsed", uri).titleText)
        assertEquals("Fixture", parser.htmlWithXmlCharacters("unparsed", uri).titleText)
        assertEquals("Fixture", parser.xml("unparsed", uri).titleText)
        assertEquals(listOf(DocumentFormat.HTML, DocumentFormat.HTML_WITH_XML_CHARACTERS, DocumentFormat.XML), formats)
    }

    @Test
    fun nestedDslNavigationAndComparisonWorkWithoutTheBuiltInParser() {
        val link = Fixture("a", "Read", mapOf("href" to "guide", "download" to ""))
        val parser = DocumentParser { _, _, _ -> page(link, Fixture("a", "Read", link.attributeMap)) }
        val doc = parser.html("fixture")
        val item = doc.extract { main { a { findFirst() } } }
        assertEquals("Read", item.text)
        assertEquals("", item.attribute("download"))
        assertNull(item.attribute("missing"))
        assertEquals("https://example.org/guide", item.absoluteUrl("href"))
        assertEquals("main", item.parent.tagName)
        assertEquals("a", item.siblings.single().tagName)
        assertTrue(item.matchesInnerHtml("Read"))
        assertTrue(item.matchesHtml("<a>Read</a>"))
        assertEquals(listOf(Link("Read", "guide"), Link("Read", "guide")), (doc.children + item).links)
        assertEquals("Independent", htmlDocument("<p>Independent").findSingle("p").text)
    }

    @Test
    fun lookupStopsAtTheFirstMatchAndKeepsInvalidCssDistinctFromAMiss() {
        val root = page()
        val failure = SelectorParseException("malformed")
        val parser = DocumentParser { _, _, _ ->
            object : DomDocument by root {
                override fun descendants(css: String): Sequence<DomElement> = when (css) {
                    "a" -> sequence {
                        yield(Fixture("a", "First"))
                        error("Read past the first match")
                    }
                    "[" -> throw failure
                    else -> emptySequence()
                }
            }
        }
        val doc = parser.xml("fixture")
        assertEquals("First", doc.findFirst("a").text)
        assertNull(doc.findFirstOrNull("missing") { error("Unexpected callback") })
        val error = assertFailsWith<InvalidSelectorException> { doc.findFirstOrNull("[") }
        assertEquals("[", error.selector)
        assertSame(failure, error.cause)
    }
}

private fun page(vararg links: Fixture): DomDocument {
    val main = Fixture("main", children = links.toList())
    val root = Fixture("#document", children = listOf(main))
    return object : DomDocument, DomElement by root {
        override val titleText = "Fixture"
    }
}

/** Fixed test data with tag-only queries. No parser or platform DOM required. */
private class Fixture(
    override val tagName: String,
    override val text: String = "",
    override val attributeMap: Map<String, String> = emptyMap(),
    override val children: List<Fixture> = emptyList(),
) : DomElement {
    private var parent: Fixture? = null

    init {
        children.forEach { it.parent = this }
    }

    override val ownText get() = text
    override fun forEachChildNode(onText: (String) -> Unit, onElement: (DomElement) -> Unit) {
        if (text.isNotEmpty()) onText(text)
        children.forEach(onElement)
    }

    override val wholeText get() = text
    override val textContent get() = text
    override val html get() = text
    override val outerHtml get() = "<$tagName>$html</$tagName>"
    override val cssSelector get() = tagName
    override val parents get() = generateSequence(parent) { it.parent }.toList()
    override val siblings get() = parent?.children.orEmpty().filterNot { it === this }
    override val subtree: Sequence<DomElement>
        get() = sequenceOf(this) + children.asSequence().flatMap { it.subtree }

    override fun descendants(css: String): Sequence<DomElement> =
        css.split(' ').fold(sequenceOf<DomElement>(this)) { roots, tag ->
            roots.flatMap { it.subtree.drop(1) }.filter { it.tagName == tag }
        }

    override fun attribute(key: String) = attributeMap[key]
    override fun absoluteUrl(key: String) = attribute(key)?.let { "https://example.org/$it" }.orEmpty()
    override fun matchesHtml(expected: String) = outerHtml == expected
    override fun matchesInnerHtml(expected: String) = html == expected
}
