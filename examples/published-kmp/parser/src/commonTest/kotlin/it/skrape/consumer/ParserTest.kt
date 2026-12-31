package it.skrape.consumer

import it.skrape.core.extract
import it.skrape.core.htmlDocument
import it.skrape.core.jsonLdBlocks
import it.skrape.core.pageMetadata
import it.skrape.selects.eachText
import kotlin.test.Test
import kotlin.test.assertEquals

class ParserTest {
    @Test
    fun keepsRawJsonLdWithoutAJsonLibrary() {
        val raw = """{"name":"Snow & Ice"}"""
        val html = """<script></script><script type="application/ld+json">$raw</script>"""
        val block = htmlDocument(html).extract(jsonLdBlocks).single()
        assertEquals(1, block.scriptIndex)
        assertEquals(raw, block.raw)
    }

    @Test
    fun readsAnOrderedLinkPreviewWithoutTransportDependencies() {
        val html = """
            <title>Specials</title>
            <meta property="og:image" content="soup.png">
            <meta property="og:image" content="tart.png">
        """.trimIndent()
        val preview = htmlDocument(html, baseUri = "https://food.example/").extract(pageMetadata)
        assertEquals("Specials", preview.title)
        val images = listOf("https://food.example/soup.png", "https://food.example/tart.png")
        assertEquals(images, preview["og:image"].map { it.url })
    }

    @Test
    fun distinguishesRawDomTextFromExplicitBreaks() {
        val price = htmlDocument("<span>12<br>34</span>").findSingle("span")
        assertEquals("1234", price.textContent)
        assertEquals("12\n34", price.wholeText)
    }

    @Test
    fun parsesWithoutTheHttpOrBrowserModules() {
        assertEquals("A & B", linkText("<a href='/'>A &amp; B"))
        assertEquals("Pear", productName("<Product>Pear</Product>"))
    }

    @Test
    fun selectsRowsAfterRecoveringAnIncompleteTable() {
        val page = htmlDocument("<table>loose<tr><td>first<tr><td>second<tr><td>third")
        val table = page.findSingle("table")
        val rows = table.findSingle("tbody")

        assertEquals("first second third", table.text)
        assertEquals(listOf("second", "third"), rows.findAll("tr + tr > td").eachText)
        assertEquals(listOf("first", "third"), rows.findAll("tr:nth-child(2n + 1) > td").eachText)
    }
}
