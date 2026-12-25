package it.skrape.selects

import it.skrape.core.htmlDocument
import it.skrape.selects.html5.article
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class GroupedSelectorTest {
    private val page = htmlDocument(
        """
        <article><p class="lead" title="a,b">one</p><a class="x,y">inside</a><div><p>nested</p></div></article>
        <aside><p>two</p><a class="lead">outside</a></aside>
        <footer><p>unrelated</p><a>footer</a></footer>
        """.trimIndent(),
    )

    @Test
    fun everyChildBranchRespectsItsParentAndDocumentOrder() {
        page.article {
            assertEquals(listOf("one", "inside", "nested"), findAll("a, p, .lead").eachText)
            assertEquals(listOf("one", "inside"), findAll("> p, > a").eachText)
            assertEquals(listOf("inside"), findAll("aside p, a").eachText)
        }
    }

    @Test
    fun everyParentBranchConstrainsTheChildSelection() {
        page.selection("article, aside") {
            assertEquals(listOf("one", "nested", "two"), findAll("p").eachText)
            "p, a" {
                withClass("lead")
                assertEquals(listOf("one", "outside"), eachText)
                assertEquals(eachText, page.findAll(toCssSelector).eachText)
            }
        }
    }

    @Test
    fun filtersApplyToEveryBranchWithoutSplittingLiteralOrNestedCommas() {
        val matches = page.selection("p, a") {
            withClass("lead")
            eachText
        }
        assertEquals(listOf("one", "outside"), matches)
        page.article {
            assertEquals(listOf("one", "inside"), findAll("""[title="a,b"], .x\,y""").eachText)
            assertEquals(listOf("one", "nested"), findAll(":is(p, aside), h1").eachText)
        }
    }

    @Test
    fun literalBracketsInTextKeepTheNextBranchInsideTheArticle() {
        val doc = htmlDocument("<article><p>[New]</p><a>inside</a></article><a>outside</a>")
        doc.article {
            assertEquals(listOf("[New]", "inside"), findAll("p:contains([New), a").eachText)
            assertEquals(listOf("[New]", "inside"), findAll("p:contains(New]), a").eachText)
        }
    }

    @Test
    fun nestedSelectorListsKeepCssEscapesSeparateFromRegexLiterals() {
        val doc = htmlDocument("""<article><p class="Q">one</p><a>inside</a></article><a>outside</a>""")
        doc.article {
            assertEquals(listOf("one", "inside"), findAll(""":is(.\Q, h2), a""").eachText)
        }
    }

    @Test
    fun filtersAndGroupedParentsApplyToEachRelativeBranchAfterLiteralText() {
        val doc = htmlDocument(
            """
            <article><a class="lead">first</a><p>[New]</p></article>
            <aside><p class="lead">[New]</p><div><a class="lead">nested</a></div></aside>
            <footer><a class="lead">outside</a></footer>
            """.trimIndent(),
        )
        doc.selection("article, aside") {
            "> :is(p:contains([New), h2), > a" {
                withClass("lead")
                assertEquals(listOf("first", "[New]"), eachText)
                assertEquals(eachText, doc.findAll(toCssSelector).eachText)
            }
        }
    }

    @Test
    fun firstMatchStaysWithinTheSelectedElement() {
        val aside = page.findFirst("aside")
        assertEquals("two", aside.findFirst("a, p").text)
        assertEquals("outside", aside.selection("a, article") { findFirst().text })
        assertNull(aside.findFirstOrNull("article, footer"))
        assertFailsWith<InvalidSelectorException> { aside.findFirstOrNull("a, [") }
    }

    @Test
    fun errorsReferToTheSameSelectorAsTheLookup() {
        page.article {
            val query = "missing, absent" { toCssSelector }
            val error = assertFailsWith<ElementNotFoundException> { findFirst("missing, absent") }
            assertContains(error.message.orEmpty(), query)
            assertFailsWith<InvalidSelectorException> { findFirstOrNull("p, [") }
        }
    }

    @Test
    fun quotedAttributeValuesPreserveSupplementaryCharacters() {
        val doc = htmlDocument("""<p title="a'😃&quot;c">yes</p><p title="a'😅&quot;c">no</p>""")
        doc.selection("p") {
            withAttribute("title", "a'😃\"c")
            assertEquals(listOf("yes"), eachText)
        }
    }
}
