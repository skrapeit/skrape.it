package it.skrape.core

import it.skrape.selects.InvalidSelectorException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MainContentTest {
    private val prose =
        "A guide to local train services, including departure times, delays and connections to the coast."

    @Test
    fun explicitSelectionNeverFallsBackToTheHeuristic() {
        val page = htmlDocument("<article>$prose</article><aside><p id=short>05:30</p><p>07:30</p></aside>")
        val manual = page.mainContent("#short")
        assertEquals(MainContentReason.EXPLICIT_SELECTOR, manual.reason)
        assertEquals("05:30", manual.element?.text)

        val missing = page.mainContent("#absent")
        assertEquals(MainContentReason.SELECTOR_NOT_FOUND, missing.reason)
        assertTrue(missing.candidates.isEmpty())
        assertNull(missing.element)

        val multiple = page.mainContent("aside p")
        assertEquals(MainContentReason.MULTIPLE_MATCHES, multiple.reason)
        assertNull(multiple.element)
        assertEquals(listOf("05:30", "07:30"), multiple.candidates.map { it.text })
        assertFailsWith<IllegalArgumentException> { page.mainContent(" ") }
        assertFailsWith<InvalidSelectorException> { page.mainContent("[") }
    }

    @Test
    fun automaticSelectionIncludesTheReceiverAndManualSelectionStaysInsideIt() {
        val page = htmlDocument("<article><p>$prose</p></article><p id=outside>$prose</p>")
        val story = page.findSingle("article")
        assertEquals("article", story.mainContent().element?.tagName)
        assertEquals(MainContentReason.SELECTOR_NOT_FOUND, story.mainContent("#outside").reason)
        assertEquals("p", story.mainContent("p").element?.tagName)
    }

    @Test
    fun scopedAutomaticSelectionRespectsExcludedAncestors() {
        val page = htmlDocument("""
            <div hidden><section><article id=hidden>$prose</article></section></div>
            <a href="/news"><article id=link>$prose</article></a>
            <nav><article id=menu>$prose</article></nav>
        """.trimIndent())
        for (selector in listOf("#hidden", "#link", "#menu")) {
            val story = page.findSingle(selector)
            assertEquals(MainContentReason.INSUFFICIENT_TEXT, story.mainContent().reason)
            assertEquals(MainContentReason.EXPLICIT_SELECTOR, page.mainContent(selector).reason)
        }
    }

    @Test
    fun doesNotCountWhitespaceLinksOrExcludedSubtreesAsProse() {
        val page = htmlDocument("""
            <main>
              <header>$prose</header><nav>$prose</nav><footer>$prose</footer>
              <div role="navigation">$prose</div><aside>$prose</aside>
              <p aria-hidden="true">$prose</p><template>$prose</template>
              <script>$prose</script><noscript>$prose</noscript><style>$prose</style>
              <a href="/news"><article>$prose</article></a>
              <p>${" ".repeat(100)}Latest</p>
            </main>
        """.trimIndent())
        val result = page.mainContent()
        assertNull(result.element)
        assertEquals(MainContentReason.INSUFFICIENT_TEXT, result.reason)
    }

    @Test
    fun distinguishesACompactBlockFromTheSameTextInManyWrappers() {
        val spans = prose.map { "<span>$it</span>" }.joinToString("")
        val page = htmlDocument("<section>$spans</section><section id=compact>$prose</section>")
        val result = page.mainContent()
        assertEquals(MainContentReason.TEXT_DENSITY, result.reason)
        assertEquals("compact", result.element?.attribute("id"))
    }

    @Test
    fun linksCanChangeTheSelectionWithoutChangingAHeading() {
        val page = htmlDocument("""
            <article id=directory><h2>Trains</h2>$prose<a href="/more">$prose</a></article>
            <article id=story><h2>Trains</h2>$prose</article>
        """.trimIndent())
        assertEquals("story", page.mainContent().element?.attribute("id"))
    }

    @Test
    fun reportsNearTiesAndKeepsOnlyTheTwoBestCandidates() {
        val result = htmlDocument("""
            <main><article id=a>$prose</article><article id=b>$prose!</article><article id=c>$prose</article></main>
        """.trimIndent()).mainContent()
        assertNull(result.element)
        assertEquals(MainContentReason.AMBIGUOUS, result.reason)
        assertEquals(listOf("b", "a"), result.candidates.map { it.attribute("id") })
    }

    @Test
    fun ambiguityIncludesExactlyNinetyPercentOfTheBestScore() {
        fun compare(length: Int) = htmlDocument(
            "<article>${"a".repeat(100)}</article><article>${"b".repeat(length)}</article>",
        ).mainContent().reason

        assertEquals(MainContentReason.AMBIGUOUS, compare(90))
        assertEquals(MainContentReason.SEMANTIC_LANDMARK, compare(89))
    }

    @Test
    fun countsVisibleNonWhitespaceCharactersAtTheBoundary() {
        val short = "学".repeat(79)
        assertNull(htmlDocument("<article>$short</article>").mainContent().element)
        assertNull(htmlDocument("<article>$short&shy;</article>").mainContent().element)
        assertEquals("article", htmlDocument("<article>$short 文</article>").mainContent().element?.tagName)
    }

    @Test
    fun nestedWrappersDoNotCompeteWithTheirOwnStory() {
        val markup = "<div>".repeat(500) + "<article>$prose</article>" + "</div>".repeat(500)
        val result = htmlDocument(markup).mainContent()
        assertEquals(MainContentReason.SEMANTIC_LANDMARK, result.reason)
        assertEquals("article", result.element?.tagName)
    }

    @Test
    fun combinesProseSectionsInsideAnArticleButNotSeparateColumnsInsideMain() {
        val sections = "<section>$prose</section><section>$prose</section>"
        val article = htmlDocument("<article>$sections</article>").mainContent()
        assertEquals("article", article.element?.tagName)
        val columns = htmlDocument("<main>$sections</main>").mainContent()
        assertEquals(MainContentReason.AMBIGUOUS, columns.reason)
    }

    @Test
    fun anIndependentLandmarkOutsideTheTopTwoStillPreventsCombiningSections() {
        val text = "a".repeat(200)
        val result = htmlDocument("""
            <article><div>
              <section id=left>$text</section><section id=right>$text</section>
              <article>${"b".repeat(95)}</article>
            </div></article>
        """.trimIndent()).mainContent()
        assertEquals(MainContentReason.AMBIGUOUS, result.reason)
        assertEquals(listOf("left", "right"), result.candidates.map { it.attribute("id") })
    }

    @Test
    fun doesNotPromoteLinkedCardsOrNavigationWhenScopedToTheirContainer() {
        val page = htmlDocument("""
            <a href="/news"><article>$prose</article></a>
            <div role=" NAVIGATION "><article>$prose</article></div>
        """.trimIndent())
        assertNull(page.mainContent().element)
        assertNull(page.findSingle("a").mainContent().element)
    }

    @Test
    fun longSubscriptionTeasersCanStillBeSelected() {
        val result = htmlDocument("<article>$prose<p>Subscribe to continue.</p></article>").mainContent()
        assertEquals(MainContentReason.SEMANTIC_LANDMARK, result.reason)
        assertEquals("Subscribe to continue.", result.element?.findSingle("p")?.text)
    }
}
