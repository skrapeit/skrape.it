package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals

class EntityBufferTest {
    @Test
    fun keepsBothCodePointsAndSupplementaryCharactersInTextAndAttributes() {
        val refs = "&#x1F350;&NotEqualTilde;&amp;&#128512;&ldquo;x&rdquo;"
        val text = "🍐\u2242\u0338&😀“x”"
        val doc = htmlDocument("""<title>$refs</title><p data-note="$refs">$refs</p><p>&NotEqualTilde;</p>""")
        val paragraphs = doc.findAll("p")

        assertEquals(text, doc.titleText)
        assertEquals(text, paragraphs.first().attribute("data-note"))
        assertEquals(listOf(text, "\u2242\u0338"), paragraphs.map { it.wholeText })
    }

    @Test
    fun resetsBetweenLongShortAndUnsplitTokens() {
        val long = "abc".repeat(8192)
        val values = listOf("ü", long, "", "x", "ß", "")
        val items = values.joinToString("") { """<li a="&amp;$it" b="$it&amp;">$it&amp;$it<span>ok</span>&lt;</li>""" }
        val nodes = htmlDocument("<ul>$items</ul>").findAll("li")

        assertEquals(values.map { "$it&${it}ok<" }, nodes.map { it.wholeText })
        assertEquals(values.map { "&$it" }, nodes.map { it.attribute("a") })
        assertEquals(values.map { "$it&" }, nodes.map { it.attribute("b") })
    }

    @Test
    fun keepsRawTextAndDecodesOnlyOnceInRcdataAndXml() {
        val source = "&amp;lt;&#x1F350;"
        val html = htmlDocument("<script>$source</script><textarea>$source</textarea>")
        assertEquals("&lt;🍐", html.findFirst("textarea").wholeText)
        assertEquals(source, html.findFirst("script").html)
        val element = xmlDocument("""<e a="$source">$source</e>""").findFirst("e")
        assertEquals("&lt;🍐", element.wholeText)
        assertEquals("&lt;🍐", element.attribute("a"))
    }
}
