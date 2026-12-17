package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals

class HtmlReferenceTest {
    @Test
    fun replacesNullAndSurrogateReferencesInHtml() {
        val refs = "x&#0;&#xD800;&#xDFFF;&#x110000;&#x1F350;"
        val node = htmlDocument("""<p a="$refs">$refs</p>""").findFirst("p")
        val expected = "x\uFFFD\uFFFD\uFFFD\uFFFD🍐"

        assertEquals(expected, node.wholeText)
        assertEquals(expected, node.attribute("a"))
    }

    @Test
    fun decodesLegacyNamesBeforePunctuationInHtmlAttributes() {
        val refs = "&pound_id=23 &copy- &copy= &copyA &copy5 &copy;_"
        val node = htmlDocument("""<p a="$refs"></p>""").findFirst("p")

        assertEquals("£_id=23 ©- &copy= &copyA &copy5 ©_", node.attribute("a"))
        assertEquals("&pound_id", xmlDocument("""<p a="&pound_id"/>""").findFirst("p").attribute("a"))
    }
}
