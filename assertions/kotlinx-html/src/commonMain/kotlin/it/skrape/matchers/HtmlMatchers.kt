package it.skrape.matchers

import it.skrape.selects.DocElement
import it.skrape.selects.matchesHtml
import it.skrape.selects.matchesInnerHtml
import kotlinx.html.TagConsumer
import kotlinx.html.stream.createHTML

/** Matches the selected element, including its tag and attributes, against a kotlinx.html block. */
public infix fun DocElement?.toMatchHtml(expected: TagConsumer<*>.() -> Unit): DocElement =
    toBePresent.apply {
        val markup = createHTML(prettyPrint = false).apply(expected).finalize()
        if (!matchesHtml(markup)) outerHtml.generalAssertion(false, markup, "matches HTML")
    }

/** Matches only the contents of the selected element. The block may emit several siblings. */
public infix fun DocElement?.toHaveInnerHtml(expected: TagConsumer<*>.() -> Unit): DocElement =
    toBePresent.apply {
        val markup = createHTML(prettyPrint = false).apply(expected).finalize()
        if (!matchesInnerHtml(markup)) html.generalAssertion(false, markup, "has inner HTML")
    }
