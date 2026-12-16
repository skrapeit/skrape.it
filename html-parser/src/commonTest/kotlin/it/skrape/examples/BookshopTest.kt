package it.skrape.examples

import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.article
import it.skrape.selects.html5.h1
import it.skrape.selects.html5.h2
import kotlin.test.Test
import kotlin.test.assertEquals

/** The two versions of the bookshop example in the extraction guide. */
class BookshopTest {
    private data class Author(val name: String, val city: String?)
    private data class Book(val title: String, val url: String, val author: Author?, val tags: List<String>)
    private data class Bookshop(val name: String, val picks: List<Book>)

    private val author = extractor {
        Author(
            name = ".name" { text },
            city = ".city" { textOrNull },
        )
    }

    private val book = extractor {
        Book(
            title = h2 { text },
            url = "h2 a" { absoluteUrl("href") },
            author = ".byline" { findFirstOrNull(author) },
            tags = ".tag" { eachText },
        )
    }

    private val bookshop = extractor {
        Bookshop(
            name = h1 { text },
            picks = "#staff-picks" {
                article(".book[data-id]") { each(book) }
            },
        )
    }

    private val page = htmlDocument(
        """
        <h1>Paper Moon</h1>
        <section id="staff-picks">
          <article class="book" data-id="tides" lang="en">
            <h2><a href="/books/tides">Tides</a></h2>
            <p class="byline">
              <b class="name">Lea Park</b>
              <span class="city">Busan</span>
            </p>
            <span class="tag">Sea</span>
            <span class="tag">Poetry</span>
          </article>
          <article class="book" data-id="atlas" lang="en">
            <h2><a href="/books/atlas">Night Atlas</a></h2>
          </article>
        </section>
        <article class="book" data-id="outside" lang="en"><h2>Outside the picks</h2></article>
        """.trimIndent(),
        baseUri = "https://books.example/",
    )

    @Test
    fun reusableAndInlineMappingsProduceTheSameBooks() {
        val inlineShop = page.extract {
            Bookshop(
                name = h1 { text },
                picks = "#staff-picks" {
                    article {
                        withClass("book")
                        withAttribute("data-id")
                        each {
                            Book(
                                title = h2 { text },
                                url = "h2 a" { absoluteUrl("href") },
                                author = ".byline" {
                                    findFirstOrNull {
                                        Author(
                                            name = ".name" { text },
                                            city = ".city" { textOrNull },
                                        )
                                    }
                                },
                                tags = ".tag" { eachText },
                            )
                        }
                    }
                },
            )
        }
        val expected = Bookshop(
            "Paper Moon",
            listOf(
                Book(
                    "Tides",
                    "https://books.example/books/tides",
                    Author("Lea Park", "Busan"),
                    listOf("Sea", "Poetry"),
                ),
                Book("Night Atlas", "https://books.example/books/atlas", null, emptyList()),
            ),
        )
        assertEquals(expected, inlineShop)
        assertEquals(expected, page.extract(bookshop))
        assertEquals(expected.picks.first(), page.findFirst("article").extract(book))
    }
}
