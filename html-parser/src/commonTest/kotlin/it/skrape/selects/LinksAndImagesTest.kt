package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinksAndImagesTest {
    private val doc = htmlDocument(
        """
        <main>
          <a href="/1">More</a>
          <div>
            <a href="/1">More</a>
            <a href="/2"><b>More</b></a>
            <a href="/1">Details</a>
            <a>Unlinked</a>
          </div>
          <img src="a.png"><img src="a.png"><img src="b.png">
          <img src="a.png" alt=""><img src="a.png" alt="Logo">
          <img src="b.png" alt="Logo"><img alt="No source">
        </main>
        """.trimIndent(),
    )

    @Test
    fun linksPreserveOrderAndSupportDistinctPairsOrUrls() {
        val more = Link("More", "/1")
        val other = Link("More", "/2")
        val details = Link("Details", "/1")
        assertEquals(listOf(more, more, other, details), doc.links)
        assertEquals(listOf(more, other, details), doc.links.distinct())
        assertEquals(listOf(more, other), doc.links.distinctBy { it.url })
        assertEquals(listOf(more), doc.findFirst("a").links)
        assertEquals(doc.links, doc.findAll("main, div, a").links)
        assertEquals(doc.links.distinct(), doc.findAll("a").links.distinct())
    }

    @Test
    fun imagesKeepMissingAndEmptyAltAndDeduplicateOnlyEqualPairs() {
        val missing = Image(null, "a.png")
        val other = Image(null, "b.png")
        val empty = Image("", "a.png")
        val logo = Image("Logo", "a.png")
        val secondLogo = Image("Logo", "b.png")
        assertEquals(listOf(missing, missing, other, empty, logo, secondLogo), doc.images)
        assertEquals(listOf(missing, other, empty, logo, secondLogo), doc.images.distinct())
        assertEquals(listOf(missing), doc.findFirst("img").images)
        assertEquals(doc.images, doc.findAll("main, img").images)
        assertEquals(doc.images.distinct(), doc.findAll("img").images.distinct())
    }

    @Test
    fun imagesUseTheSameTagMatchingAsCssInXml() {
        val page = xmlDocument(
            "<root><IMG src='upper'/><img src='photo'/><ımg src='dotless'/><İmg src='dotted'/></root>",
        )
        assertEquals(listOf("upper"), page.findAll("IMG[src]").eachSrc)
        assertEquals(listOf("photo"), page.findAll("img[src]").eachSrc)
        assertEquals(listOf(Image(null, "photo")), page.images)
        assertEquals(page.images, page.findAll().images)
    }

    @Test
    fun emptySelectionsHaveNoLinksOrImages() {
        val empty = doc.findAll("aside")
        assertTrue(empty.links.isEmpty())
        assertTrue(empty.images.isEmpty())
    }
}
