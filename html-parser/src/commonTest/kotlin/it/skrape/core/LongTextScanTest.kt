package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LongTextScanTest {
    @Test
    fun scansLongTextAndAttributesAcrossEntitiesAndTagBoundaries() {
        val text = "LangeÜberschrift🍐".repeat(4096)
        val html = """<p data-note='$text&amp;ä' title="$text&amp;ö">$text&amp;ß<b>Ende</b></p>"""
        val paragraph = htmlDocument(html).findFirst("p")

        assertEquals("$text&ä", paragraph.attribute("data-note"))
        assertEquals("$text&ö", paragraph.attribute("title"))
        assertEquals("$text&ß", paragraph.ownText)
        assertEquals("Ende", paragraph.findFirst("b").text)
    }

    @Test
    fun keepsRawTextAndStopsAtTheClosingTag() {
        val css = "a::after{content:'A&B'}".repeat(1024)
        val document = htmlDocument("<style>$css</style><p>next</p>")

        assertTrue(css in document.findFirst("style").outerHtml)
        assertEquals("next", document.findFirst("p").text)
    }
}
