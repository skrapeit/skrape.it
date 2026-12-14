package it.skrape.core

import it.skrape.selects.eachText
import it.skrape.selects.html5.button
import kotlin.test.Test
import kotlin.test.assertEquals

class ParserTest {

    @Test
    fun parsesHtmlFromDecodedStrings() {
        val markup = "<title>my title</title><p>my paragraph</p>"
        val document = htmlDocument(markup)

        assertEquals("my title", document.titleText)
        assertEquals("my paragraph", htmlDocument(markup) { findFirst("p").text })
    }

    @Test
    fun recoversMalformedHtmlAndDecodesEntities() {
        val doc = htmlDocument("<ul><li>one &amp; two<li>three</ul>")

        assertEquals(listOf("one & two", "three"), doc.findAll("ul > li").eachText)
    }

    @Test
    fun resolvesRelativeUrlsAgainstTheBaseUri() {
        val doc = htmlDocument(
            """<a href="../article?one=1&amp;two=2">Read</a>""",
            baseUri = "https://example.test/news/index.html",
        )

        val link = doc.findFirst("a")
        assertEquals("../article?one=1&two=2", link.attribute("href"))
        assertEquals("https://example.test/article?one=1&two=2", link.absoluteUrl("href"))
        assertEquals("", link.absoluteUrl("src"))
    }

    @Test
    fun preservesCaseAndSelfClosingElementsInXml() {
        val markup = """<Plants xml:lang="en"><Plant Name="Rose"/><Plant Name="Tulip"/></Plants>"""
        val names = xmlDocument(markup) {
            assertEquals("en", findFirst("Plants").attribute("xml:lang"))
            findAll("Plants > Plant").map {
                assertEquals("Plant", it.tagName)
                it.attribute("Name")
            }
        }

        assertEquals(listOf("Rose", "Tulip"), names)
    }

    @Test
    fun turnsValuelessHtmlAttributesIntoEmptyStrings() {
        val attributes = htmlDocument("<button disabled>submit</button>") {
            button { findFirst { attributes } }
        }

        assertEquals(mapOf("disabled" to ""), attributes)
    }
}
