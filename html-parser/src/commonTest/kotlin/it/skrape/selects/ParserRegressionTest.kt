package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ParserRegressionTest {
    @Test
    fun readsDomTextWithoutAddingLayoutOrDecodingScriptData() {
        val page = htmlDocument(
            """<main>a<br>b  <b>&amp;</b><!--skip--><style>i{}</style><script>"&amp;"</script></main>""",
        )

        assertEquals("""ab  &i{}"&amp;"""", page.findSingle("main").textContent)
        assertEquals("", page.findSingle("br").textContent)
        assertEquals("&", page.findSingle("b").textContent)
        assertEquals("a\nb  &", page.findSingle("main").wholeText)
    }

    @Test
    fun resolvesColonsInPathsQueriesAndNetworkReferences() {
        val base = "https://shop.test/a/b?old"
        assertEquals("https://cdn.test:8080/a", resolve(base, "//cdn.test:8080/a"))
        assertEquals("https://shop.test/a:b", resolve(base, "/a:b"))
        assertEquals("https://shop.test/a/b?next=https://x", resolve(base, "?next=https://x"))
        assertEquals("https://shop.test/a/b?old#tab:2", resolve(base, "#tab:2"))
        assertEquals("mailto:a@shop.test", resolve(base, "mailto:a@shop.test"))
    }

    @Test
    fun trimsUrlBoundariesWithoutChangingTheAttribute() {
        val href = " https://other.test/x "
        val link = htmlDocument("<a href='$href'>link</a>", "https://a.test/p/").findSingle("a")
        assertEquals("https://other.test/x", link.absoluteUrl("href"))
        assertEquals(href, link.attribute("href"))
    }

    @Test
    fun resolvesPaddedReferencesAgainstTheHtmlBase() {
        val doc = htmlDocument(
            """<base href=" https://cdn.test/p/ "><a href=" x%20y?q=a%20b#part "></a><a href="   "></a>""",
            "https://a.test/",
        )
        assertEquals("https://cdn.test/p/x%20y?q=a%20b#part", doc.findFirst("a").absoluteUrl("href"))
        assertEquals("https://cdn.test/p/", doc.findLast("a").absoluteUrl("href"))
    }

    @Test
    fun keepsPathAndSuffixBoundariesWhenResolvingLinks() {
        assertEquals("https://a/b/d", resolve("https://a/b/c#frag?q", "d"))
        assertEquals("https://a/d", resolve("https://a?redirect=/b/c", "d"))
        assertEquals("https://a/b/", resolve("https://a/b/c/d", ".."))
        assertEquals("https://a/b//c?q=../x", resolve("https://a/b/", ".//c?q=../x"))
        assertEquals("file:///b", resolve("file:///a", "b"))
        assertEquals("file:/assets/", resolve("file:/pages/index", "../assets/."))
        assertEquals("https://a/b/", resolve("https://a/b/c/", "fi\tles/../.."))
        assertEquals("", resolve("", "a/b:c"))
    }

    @Test
    fun comparesNestedTemplateContentsEvenWhenOnlyOneTreeExposesThem() {
        val inner = "<template><template><b>hello</b></template></template>"
        val div = htmlDocument("<div>$inner</div>").findFirst("div")
        assertTrue(div.matchesInnerHtml(inner))
        assertTrue(div.matchesHtml("<div>$inner</div>"))
        assertFalse(div.matchesInnerHtml(inner.replace("hello", "other")))
        val empty = htmlDocument("<div><template></template></div>").findFirst("div")
        assertFalse(empty.matchesInnerHtml(inner))
    }

    @Test
    fun parsesSignedCssProgressionsWithWhitespace() {
        val doc = htmlDocument("<ul><li>a<li>b<li>c<li>d</ul>")
        assertEquals(listOf("a", "c"), doc.findAll("li:nth-child(2n + 1)").eachText)
        assertEquals(listOf("b", "d"), doc.findAll("li:nth-last-child(2n - 1)").eachText)
        assertEquals(listOf("a", "b"), doc.findAll("li:nth-of-type(-n + 2)").eachText)
        assertEquals("c", doc.findSingle("li:nth-last-of-type(+2)").text)
        assertEquals("a", doc.findSingle("li:nth-child(2147483647n + 1)").text)
        assertEquals(listOf("c", "d"), doc.findAll("li:nth-child(n+3)").eachText)
        assertEquals(listOf("b", "d"), doc.findAll("li:nth-child(2n)").eachText)
    }

    @Test
    fun rejectsIncompleteSelectorsEvenForOptionalLookups() {
        val doc = htmlDocument("<p>1</p>")
        val selectors = listOf(
            "p:nth-child(2n1)", "p:nth-child(n 1)", "p:eq()", "p:eq(2x)", "p:has", "p:not(b", "p)",
            "p:contains!", ":contains()", ":containsWholeText()", ":containsData()",
            ":matches()", ":matchesWholeText()",
            "p#", "#.card", ".#id", "[]", "[abs:]", "#bad\\\nname", "p[data-id=]",
        )
        for (invalid in selectors) {
            assertFailsWith<InvalidSelectorException>(invalid) { doc.findFirstOrNull(invalid) }
        }
    }

    @Test
    fun rejectsMissingAttributeOperandsBeforeMatching() {
        val page = htmlDocument("<i data-id=''>empty</i>")
        for (operator in listOf("=", "!=", "^=", "$=", "*=", "~=")) {
            for (operand in listOf("", " \t\n")) {
                val selector = "b[data-id$operator$operand]"
                assertFailsWith<InvalidSelectorException>(selector) { page.findAll(selector) }
                assertFailsWith<InvalidSelectorException>(selector) { page.findFirst(selector) }
                assertFailsWith<InvalidSelectorException>(selector) { page.findFirstOrNull(selector) }
            }
        }
        assertFailsWith<InvalidSelectorException> { page.findFirstOrNull("i[data-id=]") }
        assertEquals("empty", page.findFirstOrNull("i[data-id]")?.text)
        assertEquals("empty", page.findFirstOrNull("i[data-id='']")?.text)
        assertEquals("empty", page.findFirstOrNull("""i[data-id=""]""")?.text)
        assertNull(page.findFirstOrNull("i[data-id=missing]"))
    }

    @Test
    fun supportsCaseInsensitiveTextAndAttributePatterns() {
        val page = htmlDocument("<p title='Pear'>Green</p><p title='Apple'>Red</p>")
        assertEquals("Green", page.findSingle("p:matches((?i)^green$)").text)
        assertEquals("Green", page.findSingle("p[title~=(?i)^pear$]").text)
        assertNull(page.findFirstOrNull("p:matches(^green$)"))
    }

    @Test
    fun distinguishesSupplementaryCssEscapesFromSurrogates() {
        val doc = htmlDocument("<p id='&#x1d800;'>symbol</p><p id='&#xfffd;'>replacement</p>")
        assertEquals("symbol", doc.findSingle("#\\1d800").text)
        for (selector in listOf("#\\d800", "#\\0", "#\\110000", "#\\")) {
            assertEquals("replacement", doc.findSingle(selector).text, selector)
        }
    }

    @Test
    fun consumesOneWhitespaceTerminatorAfterAHexEscape() {
        val doc = htmlDocument("<p id='2fa'>code</p><p id='2&#xfffd;a'>other</p>")
        for (separator in listOf(" ", "\r\n", "\r", "\t", "\n", "\u000C")) {
            assertEquals("code", doc.findSingle("#\\32${separator}fa").text)
        }
        assertEquals("other", doc.findSingle("#2\u0000a").text)
    }

    @Test
    fun distinguishesEscapedTextFromNodePatterns() {
        val doc = htmlDocument("""<p>dir\file)<!--v2--></p><p>v2<!--draft--></p>""")
        val path = """dir\file)"""
        assertEquals(path, doc.findSingle("""p:contains(dir\\file\))""").text)
        assertEquals(path, doc.findSingle("""p:has(::comment:matches(^v\d$))""").text)
    }

    @Test
    fun matchesXmlTagSpellingInDirectAndScopedLookups() {
        val doc = xmlDocument("<Root><Item>A</Item><item>B</item><Item>C</Item></Root>")
        assertEquals(listOf("A", "C"), doc.findAll("Item").eachText)
        assertEquals("B", doc.findSingle("Root > item").text)
        assertNull(doc.findFirstOrNull("ITEM"))
        assertEquals(listOf("A", "C"), doc.selection("Root") { "Item" { eachText } })
        val root = doc.findSingle("Root")
        assertEquals("C", root.findSingle("Item:nth-of-type(2)").text)
        assertEquals("B", root.findSingle("item:only-of-type").text)
        assertEquals("A", doc.findSingle("Root:has(item) > Item:first-of-type").text)
    }

    @Test
    fun matchesXmlNamespacePrefixesAndLocalNamesWithTheirOriginalCase() {
        val doc = xmlDocument(
            """<r xmlns:N="urn:one" xmlns:n="urn:two"><N:Item>A</N:Item><N:item>B</N:item><n:Item>C</n:Item></r>""",
        )
        assertEquals("A", doc.findSingle("N|Item").text)
        assertEquals("B", doc.findSingle("N\\:item").text)
        assertEquals(listOf("A", "B"), doc.findAll("N|*").eachText)
        assertEquals(listOf("A", "C"), doc.findAll("*|Item").eachText)
        assertNull(doc.findFirstOrNull("n|item"))
    }

    @Test
    fun htmlTagSelectorsStillIgnoreCase() {
        val page = htmlDocument("<MAIN><Item>A</Item><item>B</item></MAIN>")
        assertEquals(listOf("A", "B"), page.findAll("Main > ITEM").eachText)
        assertEquals("B", page.findSingle("item:nth-of-type(2)").text)
    }

    @Test
    fun selectsXmlNamesByLocalNameOrNamespacePrefix() {
        val doc = xmlDocument("<feed><title>A</title><n:title>B</n:title><n:id>1</n:id></feed>")
        assertEquals(listOf("A", "B"), doc.findAll("*|title").eachText)
        assertEquals(listOf("B", "1"), doc.findAll("n|*").eachText)
        assertEquals("B", doc.findSingle("n\\:title").text)
    }

    @Test
    fun combinesAttributeFiltersWithoutLosingQuotedDelimiters() {
        val links = listOf("a[b].pdf", "a.pdf", "a[b].html", "old[b].pdf")
        val page = htmlDocument(links.joinToString("") { """<a href="/news/$it">$it</a>""" })
        val query = """*[href^="/news/"][href*='[b]'][href$=".pdf"][href!="/news/old[b].pdf"]"""
        assertEquals("a[b].pdf", page.findSingle(query).text)
    }

    @Test
    fun matchesSiblingNodesWithoutSkippingComments() {
        val page = htmlDocument("<p>a<!--x--><b>b</b></p><p>c<!--x-->d<i>e</i></p>")
        assertEquals("ab", page.findSingle("p:has(::comment + b)").text)
        assertEquals("cde", page.findSingle("p:has(::comment ~ i)").text)
        assertNull(page.findFirstOrNull("p:has(::comment + i)"))
        assertNull(page.findFirstOrNull("p:has(b ~ ::comment)"))
    }

    @Test
    fun generatedSelectorsRoundTripWhenSiblingsShareClasses() {
        val doc = htmlDocument("<ul id='items'><li class='row'>a<li class='row'>b</ul>")
        val selector = doc.findLast("li").toCssSelector
        assertEquals("b", doc.findSingle(selector).text)
    }

    @Test
    fun readingTheTitleNeverCreatesAnHtmlTreeInXml() {
        val doc = xmlDocument("<root/>")
        assertEquals("", doc.titleText)
        assertNull(doc.findFirstOrNull("html"))
        assertEquals(listOf("root"), doc.children.eachTagName)
    }

    @Test
    fun retainsWideXmlAttributesAndKeepsTheFirstOccurrencePerExactName() {
        val attributes = (1..600).joinToString(" ") { "a$it='$it'" }
        val root = xmlDocument("<r $attributes a1='duplicate' A1='uppercase'/>").findSingle("r")
        assertEquals(601, root.attributes.size)
        assertEquals("600", root.attribute("a600"))
        assertEquals("1", root.attribute("a1"))
        assertEquals("uppercase", root.attribute("A1"))
    }

    @Test
    fun acceptsXmlNamesBeyondAsciiAndKeepsNumericReferencesLiteral() {
        val doc = xmlDocument("<_root><Äpfel>&#128;</Äpfel><水果>pear</水果></_root>")
        assertEquals(listOf("Äpfel", "水果"), doc.findSingle("_root").children.eachTagName)
        assertEquals("\u0080", doc.findSingle("Äpfel").text)
        assertEquals("pear", doc.findSingle("水果").text)
        assertEquals("€", htmlDocument("<p>&#128;</p>").findSingle("p").text)
    }

    @Test
    fun serializesUnicodeNamesAndSupplementaryTextWithoutLosingCodeUnits() {
        val markup = """<Äpfel Größe="🍐"><水果>𝄞&#x1D800;</水果></Äpfel>"""
        val xml = xmlDocument(markup)
        val expected = "<Äpfel Größe=\"🍐\"><水果>𝄞\uD836\uDC00</水果></Äpfel>"
        assertEquals(expected, xml.outerHtml)
    }

    @Test
    fun selectorTraversalStopsAtTheSuppliedRootAndHandlesMixedSiblings() {
        val page = htmlDocument("<main><i>a</i> text <b>b</b><!--x--><i>c</i></main><i>outside</i>")
        val root = page.findFirst("main")
        assertEquals(listOf("a", "c"), root.findAll("i, b + i").eachText)
        assertEquals("c", root.findSingle("i:nth-of-type(2)").text)
        assertEquals("a", root.findSingle("i:nth-last-of-type(2)").text)
        assertEquals("c", root.findSingle("i:nth-child(3)").text)
        assertEquals("main", page.findSingle("main:has(b + i)").tagName)
        assertEquals(listOf("a", "c"), root.findAll("main > i").eachText)
        assertEquals(listOf("a", "c"), root.findAll("> i").eachText)
        assertEquals("c", root.findFirst("b + i").text)
        assertEquals("c", root.findSingle("b ~ i").text)
        assertNull(root.findFirstOrNull("main"))
        assertNull(root.findFirstOrNull("body > main > i"))
        assertNull(root.findFirstOrNull("body main i"))
    }

    @Test
    fun anchorsSiblingSearchesInHasToTheirOwnSelectorBranch() {
        val page = htmlDocument("<main></main><b></b><i><em></em></i>")
        assertNull(page.findFirstOrNull("main:has(b + i)"))
        assertNull(page.findFirstOrNull("main:has(b ~ i)"))
        assertNull(page.findFirstOrNull("main:has(+ span, i)"))
        for (query in listOf("+ b", "~ i", "+ span, + b", "+ b + i", "~ i > em")) {
            assertEquals("main", page.findSingle("main:has($query)").tagName, query)
        }
    }

    @Test
    fun resolvesOnlyTheRequestedXmlAttribute() {
        val base = "https://shop.test/"
        val link = xmlDocument("<a Href='/a' href='/b'/>", base).findSingle("a")
        assertEquals(base + "a", link.absoluteUrl("Href"))
        assertEquals(base + "b", link.absoluteUrl("href"))
        assertEquals("", link.absoluteUrl("HREF"))
        assertEquals(base + "b", htmlDocument("<a href='/b'>", base).findSingle("a").absoluteUrl("HREF"))
    }

    @Test
    fun matchingTextKeepsTheOriginalTreeAndCachedViewsIntact() {
        val page = htmlDocument("<p class='a'>one<b>two</b>three</p>")
        val paragraph = page.findSingle("p")
        val markup = paragraph.outerHtml
        assertEquals(listOf("b"), paragraph.children.eachTagName)
        repeat(2) {
            assertEquals(listOf("one", "three"), page.findAll("p.a:matchText").eachText)
            assertEquals("two", page.findSingle("p > b:matchText").text)
            assertEquals(listOf("b"), paragraph.findAll("*").eachTagName)
            assertEquals(listOf("b"), paragraph.children.eachTagName)
            assertEquals(markup, page.findSingle("p").outerHtml)
        }
    }

    @Test
    fun allowsWhitespaceAroundAttributeOperators() {
        val page = htmlDocument("<i data-id='42'>item</i><i data-id='13'>other</i>")

        assertEquals(listOf("item"), page.findAll("i[data-id='42']").eachText)
        assertEquals(listOf("item"), page.findAll("i[data-id = '42']").eachText)
        assertEquals(listOf("item"), page.findAll("i[data-id =\t'42']").eachText)
        assertEquals(listOf("item"), page.findAll("""i[data-id = "42" ]""").eachText)
        assertEquals(listOf("item"), page.findAll("i[data-id = 42 ]").eachText)
        assertEquals(emptyList(), page.findAll("i[data-id = \u00A042]").eachText)
        assertEquals(listOf("other"), page.findAll("i[data-id != '42']").eachText)
        assertEquals(listOf("item"), page.findAll("i[data-id ^= '4']").eachText)
        assertEquals(listOf("item"), page.findAll("i[data-id $= '2']").eachText)
        assertEquals(listOf("item"), page.findAll("i[data-id *= '4']").eachText)
    }

    @Test
    fun keepsWhitespaceInsideQuotedAttributesAndRegexPatterns() {
        val page = htmlDocument("<i title=' red '>padded</i><i title='red'>plain</i>")

        assertEquals(listOf("padded"), page.findAll("i[title = ' red ' ]").eachText)
        assertEquals(listOf("padded"), page.findAll("i[title~= red ]").eachText)
    }

    @Test
    fun emptyStringsNeverMatchAttributeSubstrings() {
        val page = htmlDocument("<i title=''>empty</i><i title=' red '>padded</i>")

        assertEquals(listOf("empty"), page.findAll("i[title = '' ]").eachText)
        for (operator in listOf("^=", "$=", "*=")) {
            assertEquals(emptyList(), page.findAll("i[title $operator '' ]").eachText, operator)
            assertEquals(emptyList(), page.findAll("""i[title$operator""]""").eachText, operator)
            assertEquals(listOf("padded"), page.findAll("i[title $operator ' ' ]").eachText, operator)
        }
    }

    @Test
    fun attributeSelectorsRespectTheCaseOfXmlKeys() {
        val page = xmlDocument("<root><a Href='/a'/><a href='/b'/></root>")
        assertEquals("/a", page.findSingle("a[Href]").attribute("Href"))
        assertEquals("/a", page.findSingle("a[Href='/a']").attribute("Href"))
        assertEquals("/b", page.findSingle("a[href]").attribute("href"))
        assertNull(page.findFirstOrNull("a[HREF]"))
        assertNull(page.findFirstOrNull("a[^HR]"))
        assertEquals("/a", htmlDocument("<a href='/a'>").findSingle("a[HREF]").attribute("href"))
    }

    @Test
    fun nestedTextSelectorsReturnTheirSubjectWithoutEditingTheDom() {
        val page = htmlDocument("<main><p>one</p><p><b>two</b></p></main>")
        val before = page.outerHtml
        assertEquals("main", page.findSingle("main:has(p:matchText)").tagName)
        assertEquals("one", page.findSingle("p:has(p:matchText)").text)
        assertEquals(before, page.outerHtml)
    }

    private fun resolve(base: String, href: String): String =
        htmlDocument("<a href='$href'>link</a>", base).findSingle("a").absoluteUrl("href")
}
