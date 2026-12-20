package it.skrape.core

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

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
    fun removingValuelessAttributesPreservesInternalStateAndTheOriginalCopy() {
        val source = Attributes().add("id", "a").add("disabled", null).add("title", "B").add("/baseUri", "/")
        val copy = source.clone()
        for (key in listOf("disabled", "missing", "/baseUri")) copy.removeForScript(key)

        assertEquals("/", copy["/baseUri"])
        assertEquals(listOf("id", "title"), copy.map { it.key })
        assertEquals(""" id="a" title="B"""", copy.toString())
        assertNotEquals(source, copy)
        copy.add("disabled", null)
        assertEquals(source, copy)
        assertEquals(source.hashCode(), copy.hashCode())
    }

    @Test
    fun detachedTreesKeepTheirOwnSelectorScopeAndTextBoundaries() {
        val root = Element("article").attr("id", "entry")
        val text = TextNode("A  & B")
        root.appendChild(text)
        assertEquals("#entry", root.cssSelector)
        assertEquals(listOf(root), root.select("article:root"))
        assertEquals(emptyList(), root.select(":first-child, :last-child, :only-child, :only-of-type, :nth-child(1)"))
        assertNull(root.lastElementChild())
        assertEquals("A & B", text.text())
        assertEquals("A &amp; B", text.toString())
        root.appendElement("br")
        root.appendChild(TextNode("C"))
        assertEquals("A & B C", root.ownText)
        assertEquals("A  & B\nC", root.wholeText)
    }

    @Test
    fun xmlOutputProtectsRawDataWhenAdoptingHtmlNodes() {
        val xml = Parser.xmlParser().parseInput("<root/>", "").children.single()
        fun serialize(tag: String, data: String): String {
            val element = Element(tag).appendChild(DataNode(data))
            xml.appendChild(element)
            return element.html
        }
        assertEquals("//<![CDATA[\na < b\n//]]>", serialize("script", "a < b"))
        assertEquals("/*<![CDATA[*/\na > b\n/*]]>*/", serialize("style", "a > b"))
        assertEquals("<![CDATA[a & b]]>", serialize("item", "a & b"))
        assertEquals("<![CDATA[done]]>", serialize("item", "<![CDATA[done]]>"))
    }

    @Test
    fun buildingABodyReusesExistingContainersIncludingFramesets() {
        val document = Document(Parser.NAMESPACE_HTML, "https://example.test/")
        val item = document.body().appendElement("p").attr("id", "added")
        assertSame(item, document.body().children.single())
        assertEquals(document.baseUri, item.baseUri)

        val frames = Parser.htmlParser().parseInput("<frameset><frame></frameset>", "")
        assertSame(frames.select("frameset").single(), frames.body())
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
        assertEquals(Parser.NAMESPACE_XML, parser.parseInput("<p:z/>", "").children.single().tag.namespace)
    }

    @Test
    fun xmlFragmentsKeepDeclarationsDistinctFromProcessingInstructions() {
        val parser = Parser.xmlParser()
        val markup = listOf("""<!ENTITY name="a&amp;b">""", "<?ready?>", "<?task flag?>")
        val nodes = parser.parseFragmentInput(markup.joinToString(""), null, "")
        assertEquals(listOf("ENTITY", "ready", "task"), nodes.map { (it as XmlDeclaration).name() })
        assertEquals(markup, nodes.map { it.toString() })
    }

    @Test
    fun xmlOutputKeepsSupplementaryNamesAndRepairsInvalidAttributeKeys() {
        val item = Parser.xmlParser().parseInput("<item/>", "").children.single()
        item.attr("𐐀-a·b.1", "ok").attr("two words", "fixed").attr("1bad", "discarded")
        assertEquals("""<item 𐐀-a·b.1="ok" two_words="fixed" />""", item.outerHtml())
    }

    @Test
    fun preservesXmlAttributeCaseAfterCompactingDuplicateKeys() {
        val item = xmlDocument("""<item Id="1" id="2" Id="ignored" name="first" name="second" flag=""/>""")
            .findFirst("item")

        assertEquals(listOf("Id", "id", "name", "flag"), item.attributeKeys)
        assertEquals(listOf("1", "2", "first", ""), item.attributeValues)
    }
}
