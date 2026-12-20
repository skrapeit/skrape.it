package it.skrape.examples

import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.ElementNotFoundException
import it.skrape.selects.html5.a
import it.skrape.selects.html5.span
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FrontPageTest {
    private data class Story(val title: String, val url: String, val site: String?)
    private data class Source(val domain: String, val moreStories: String)

    private val story = extractor {
        Story(
            title = a { text },
            url = a { absoluteUrl("href") },
            site = ".sitestr" { textOrNull },
        )
    }

    private val frontPage = extractor { ".titleline" { each(story) } }

    private val page = htmlDocument(
        """
        <a href="newest">new</a>
        <span class="titleline">
          <a href="https://kotlinlang.org/">Kotlin</a>
          <span class="sitebit">(<a href="from?site=kotlinlang.org"><span class="sitestr">kotlinlang.org</span></a>)</span>
        </span>
        <span class="titleline">
          <a href="item?id=42">Ask HN: What are you building?</a>
        </span>
        """.trimIndent(),
        baseUri = "https://news.ycombinator.com/",
    )

    @Test
    fun keepsEachSourceWithItsHeadlineAndResolvesDiscussions() {
        val expected = listOf(
            Story("Kotlin", "https://kotlinlang.org/", "kotlinlang.org"),
            Story("Ask HN: What are you building?", "https://news.ycombinator.com/item?id=42", null),
        )
        assertEquals(expected, page.extract(frontPage))
        assertEquals(expected.first(), page.findFirst(".titleline").extract(story))
        assertEquals(expected.map { it.title }, page.extract { ".titleline > a" { eachText } })
        assertEquals(expected, page.extract {
            span {
                withClass("titleline")
                each { Story(a { text }, a { absoluteUrl("href") }, ".sitestr" { textOrNull }) }
            }
        })
    }

    @Test
    fun keepsTheOptionalLinkToMoreStoriesSeparateFromTheArticle() {
        val source = extractor { Source(".sitestr" { text }, a { absoluteUrl("href") }) }
        val readingList = extractor {
            ".titleline" {
                each { a { text } to ".sitebit" { findFirstOrNull(source) } }
            }
        }
        assertEquals(
            listOf(
                "Kotlin" to Source("kotlinlang.org", "https://news.ycombinator.com/from?site=kotlinlang.org"),
                "Ask HN: What are you building?" to null,
            ),
            page.extract(readingList),
        )
        val broken = htmlDocument("""<span class="titleline"><a>Title</a><span class="sitebit"></span></span>""")
        assertFailsWith<ElementNotFoundException> { broken.extract(readingList) }
    }

    @Test
    fun distinguishesAnEmptyFeedFromABrokenStory() {
        assertEquals(emptyList(), htmlDocument("<p>No stories</p>").extract(frontPage))
        assertFailsWith<ElementNotFoundException> {
            htmlDocument("""<span class="titleline"></span>""").extract(frontPage)
        }
    }
}
