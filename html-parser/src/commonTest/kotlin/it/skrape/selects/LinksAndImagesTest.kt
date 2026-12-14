package it.skrape.selects

import it.skrape.core.htmlDocument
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
    fun linksKeepOccurrencesAndEachLinkDeduplicatesByTextAndUrl() {
        val more = Link("More", "/1")
        val other = Link("More", "/2")
        val details = Link("Details", "/1")
        assertEquals(listOf(more, more, other, details), doc.links)
        assertEquals(listOf(more, other, details), doc.eachLink)
        assertEquals(listOf(more, other), doc.links.distinctBy { it.url })
        assertEquals(listOf(more), doc.findFirst("a").links)
        assertEquals(doc.links, doc.findAll("main, div, a").links)
        assertEquals(doc.eachLink, doc.findAll("a").eachLink)
        val visits = mutableListOf<Link>()
        doc.findAll("main, div").forEachLink { text, url -> visits.add(Link(text, url)) }
        assertEquals(doc.links, visits)
    }

    @Test
    fun imagesKeepMissingAndEmptyAltAndDeduplicateOnlyEqualPairs() {
        val missing = Image(null, "a.png")
        val other = Image(null, "b.png")
        val empty = Image("", "a.png")
        val logo = Image("Logo", "a.png")
        val secondLogo = Image("Logo", "b.png")
        assertEquals(listOf(missing, missing, other, empty, logo, secondLogo), doc.images)
        assertEquals(listOf(missing, other, empty, logo, secondLogo), doc.eachImage)
        assertEquals(listOf(missing), doc.findFirst("img").images)
        assertEquals(doc.images, doc.findAll("main, img").images)
        assertEquals(doc.eachImage, doc.findAll("img").eachImage)
        val visits = mutableListOf<Image>()
        doc.findAll("main, img").forEachImage { alt, url -> visits.add(Image(alt, url)) }
        assertEquals(doc.images, visits)
    }

    @Test
    fun emptySelectionsHaveNoLinksOrImages() {
        val empty = doc.findAll("aside")
        assertTrue(empty.links.isEmpty())
        assertTrue(empty.images.isEmpty())
        assertTrue(empty.eachLink.isEmpty())
        assertTrue(empty.eachImage.isEmpty())
    }
}
