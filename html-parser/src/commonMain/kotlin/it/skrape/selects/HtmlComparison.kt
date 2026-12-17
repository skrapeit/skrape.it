@file:MustUseReturnValues

package it.skrape.selects

/** Compares this element and its contents, ignoring attribute order and the order of CSS classes. */
public fun DocElement.matchesHtml(expected: String): Boolean =
    element.matchesHtml(expected)

/** Compares the children in this element's HTML context, including text and sibling order. */
public fun DocElement.matchesInnerHtml(expected: String): Boolean =
    element.matchesInnerHtml(expected)
