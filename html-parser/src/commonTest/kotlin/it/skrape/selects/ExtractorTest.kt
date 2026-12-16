package it.skrape.selects

import it.skrape.core.Extractor
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.core.xmlDocument
import it.skrape.selects.html5.a
import it.skrape.selects.html5.article
import it.skrape.selects.html5.h2
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExtractorTest {
    private val page = htmlDocument(
        """
        <article><h2>Outside</h2></article>
        <main>
          <article class="story"><h2>One</h2><i>A</i><i>A</i></article>
          <article class="story"><h2>Two</h2><p></p></article>
        </main>
        """.trimIndent(),
    )

    private data class Story(val title: String, val summary: String?, val tags: List<String>)

    private val story: Extractor<Story> = extractor {
        Story(h2 { text }, "p" { textOrNull }, "i" { eachText })
    }

    @Test
    fun stringAndTagScopesRespectTheEntireSelection() {
        val expected = listOf(Story("One", null, listOf("A", "A")), Story("Two", "", emptyList()))
        page.extract {
            assertEquals(expected, "main article.story" { each(story) })
            assertEquals(expected, "main" { article(".story") { each(story) } })
            assertEquals(expected, "main" {
                article {
                    withClass("story")
                    each(story)
                }
            })
            assertEquals(expected, "main article" { findAll { map(story) } })
            assertEquals(listOf("One", "Two"), "main" { article { h2 { eachText } } })
            assertEquals(listOf("article", "article"), "main article" { each { tagName } })
            assertEquals("Outside", h2 { text })
            assertEquals("Outside One Two", h2 { findAll { text } })
            assertEquals("", "p" { textOrNull })
            assertEquals("main", findFirst("main").extract { tagName })
        }
        assertEquals(expected.first(), page.findFirst(".story").extract(story))
        assertEquals("Title", htmlDocument("<title>Title</title>").extract { titleText })
    }

    @Test
    fun positionalExtractorsFollowTheExistingSelectionRules() {
        page.extract {
            ".story" {
                assertEquals("One", findFirst(story).title)
                assertEquals(findFirst { story() }, findFirstOrNull(story))
                assertEquals("Two", findLast(story).title)
                assertEquals(findLast(init = story), findLastOrNull(story))
                assertEquals(findLast(story), findByIndex(1, story))
                assertNull(findByIndexOrNull(-1, story))
                assertNull(findSingleOrNull(story))
                assertFailsWith<IllegalArgumentException> { findSingle(story) }
            }
            ".story:last-child" {
                assertEquals("Two", findSingle(story).title)
                assertEquals(findSingle(story), findSingleOrNull(story))
            }
        }
    }

    @Test
    fun missingSelectionsSkipMappingButNeverHideOtherFailures() {
        val fail = extractor<String> { error("must not run") }
        page.extract {
            "main" {
                ".missing" {
                    assertNull(textOrNull)
                    assertTrue(eachText.isEmpty())
                    assertTrue(each(fail).isEmpty())
                    assertNull(findFirstOrNull(fail))
                    assertNull(findLastOrNull(fail))
                    assertNull(findSingleOrNull(fail))
                    val error = assertFailsWith<ElementNotFoundException> { text }
                    assertTrue("main .missing" in error.message.orEmpty())
                }
            }
            assertFailsWith<InvalidSelectorException> { "article[" { textOrNull } }
            assertFailsWith<InvalidSelectorException> { "article[" { each(story) } }
            assertFailsWith<IllegalStateException> { "article" { findFirstOrNull(fail) } }
            assertFailsWith<NumberFormatException> { "article" { each { h2 { text.toInt() } } } }
            assertFailsWith<ElementNotFoundException> { "main" { findFirstOrNull { "aside" { text } } } }
        }
    }

    @Test
    fun attributesKeepMissingEmptyAndRelativeValuesDistinct() {
        htmlDocument("""<a href="next" title="">Go</a><a href="/other">More</a>""", "https://example.org/a/") {
            assertEquals("next", a { attribute("href") })
            assertEquals("", a { attribute("title") })
            assertNull(a { attribute("name") })
            assertEquals("https://example.org/a/next", "a" { absoluteUrl("href") })
            assertEquals("", "a" { absoluteUrl("src") })
            assertNull("img" { findFirstOrNull { attribute("src") } })
            assertFailsWith<ElementNotFoundException> { "img" { attribute("src") } }
            assertFailsWith<ElementNotFoundException> { "img" { absoluteUrl("src") } }
        }
    }

    @Test
    fun theSameExtractorCanReadIndependentDocumentsAndXmlElements() {
        val title = extractor { "Title" { text } }
        assertEquals("One", xmlDocument("<Title>One</Title>").extract(title))
        assertEquals(listOf("Two"), xmlDocument("<Item><Title>Two</Title></Item>") {
            "Item" { each(title) }
        })
    }
}
