package it.skrape.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MainContentFixtureTest {
    @Test
    fun selectsTheArticleBetweenNavigationAndASidebar() {
        val markup = """
            <header><nav><a href="/">News</a> <a href="/travel">Travel</a></nav></header>
            <article id="dispatch">
              <h1>The ferry returns to Willow Island</h1>
              <p>After six months of repairs, the first passenger ferry left the harbour this morning.</p>
              <p>Residents lined the pier to welcome the crew and collect the first delivery of mail.</p>
            </article>
            <aside>
              <h2>Get the morning briefing</h2>
              <p>Our editors collect the latest transport news, tide forecasts and local events
                 so that you can plan your trip before leaving home.</p>
              <a href="/newsletter">Subscribe</a>
            </aside>
        """.trimIndent()

        val result = htmlDocument(markup).mainContent()
        assertEquals(MainContentReason.SEMANTIC_LANDMARK, result.reason)
        assertEquals("dispatch", result.element?.id)
        assertEquals("The ferry returns to Willow Island", result.element?.findSingle("h1")?.text)
    }

    @Test
    fun recognisesDocumentationWithInlineLinksAndAMainRole() {
        val markup = """
            <nav><a href="/start">Getting started</a> <a href="/reference">API reference</a></nav>
            <div role="main" id="guide">
              <h1>Reading a timetable</h1>
              <p>Load the saved page with <a href="/parse">htmlDocument</a> and locate the first table
                 with <a href="/select">findFirst</a>. Use <a href="/grid">tableGrid</a> to keep each
                 departure in the right column when a heading spans several stops.</p>
              <p>See <a href="/examples">worked examples</a> and <a href="/limits">grid limits</a>.</p>
            </div>
        """.trimIndent()

        val result = htmlDocument(markup).mainContent()
        assertEquals(MainContentReason.SEMANTIC_LANDMARK, result.reason)
        assertEquals("guide", result.element?.id)
    }

    @Test
    fun reportsEqualColumnsInSourceOrderAndAcceptsAnExplicitChoice() {
        val markup = """
            <article id="west">
              <h2>West bank</h2>
              <p>The west bank trail follows the river from the bridge to the orchard.
                 A narrow path leads down to the old ferry landing.</p>
            </article>
            <article id="east">
              <h2>East bank</h2>
              <p>The east bank trail follows the river from the bridge to the orchard.
                 A narrow path leads down to the old ferry landing.</p>
            </article>
        """.trimIndent()
        val page = htmlDocument(markup)

        val result = page.mainContent()
        assertEquals(MainContentReason.AMBIGUOUS, result.reason)
        assertNull(result.element)
        assertEquals(listOf("west", "east"), result.candidates.map { it.id })

        val choice = page.mainContent(selector = "#east")
        assertEquals(MainContentReason.EXPLICIT_SELECTOR, choice.reason)
        assertEquals("east", choice.element?.id)
    }

    @Test
    fun requiresAnExplicitChoiceForAShortNotice() {
        // 79 non-whitespace characters, including the heading.
        val markup = """
            <main id="hours">
              <h1>Opening hours:</h1>
              <p>The reading room is open every day from nine to five. Closed on public holidays.</p>
            </main>
        """.trimIndent()
        val page = htmlDocument(markup)

        val result = page.mainContent()
        assertEquals(MainContentReason.INSUFFICIENT_TEXT, result.reason)
        assertNull(result.element)

        val choice = page.mainContent(selector = "#hours")
        assertEquals(MainContentReason.EXPLICIT_SELECTOR, choice.reason)
        assertEquals("hours", choice.element?.id)
    }

    @Test
    fun excludesHiddenSubscriberTextFromThePreview() {
        val markup = """
            <article id="preview">
              <h1>The last crossing</h1>
              <p>The captain tells her story.</p>
              <a href="/subscribe">Subscribe to continue reading</a>
              <div hidden>
                <p>The departure board still showed a morning service when a call came from the harbour.
                   Overnight winds had carried a fishing boat across the channel.</p>
              </div>
            </article>
        """.trimIndent()

        val result = htmlDocument(markup).mainContent()
        assertEquals(MainContentReason.INSUFFICIENT_TEXT, result.reason)
        assertNull(result.element)
    }

    @Test
    fun rejectsADirectoryWhoseTextComesFromLinks() {
        val markup = """
            <main id="directory">
              <h1>Travel resources</h1>
              <ul>
                <li><a href="/ferries">Passenger ferry timetables and ticket prices</a></li>
                <li><a href="/trains">Train connections from the harbour to the capital</a></li>
                <li><a href="/buses">Local bus routes and accessible stops</a></li>
              </ul>
            </main>
        """.trimIndent()

        val result = htmlDocument(markup).mainContent()
        assertEquals(MainContentReason.INSUFFICIENT_TEXT, result.reason)
        assertNull(result.element)
    }

    @Test
    fun findsProseAcrossParagraphsWithoutALandmark() {
        // The two paragraphs together contain exactly 80 non-whitespace characters.
        val markup = """
            <div id="log">
              <p>The tide reached the lower landing before noon.</p>
              <p>By six the boats had returned to their moorings.</p>
            </div>
            <div><a href="/archive">Earlier entries</a></div>
        """.trimIndent()

        val result = htmlDocument(markup).mainContent()
        assertEquals(MainContentReason.TEXT_DENSITY, result.reason)
        assertEquals("log", result.element?.id)
    }
}
