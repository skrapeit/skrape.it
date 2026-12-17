package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.*

/**
 * A list of [Element]s, with methods that act on every element in the list.
 *
 * To get an `Elements` object, use the [Element.select] method.
 *
 * Methods that [set][.set], [remove][.remove], or [replace][.replaceAll] Elements in the list will also act on the underlying [DOM][it.skrape.internal.parser.nodes.Document].
 *
 */

internal class Elements(delegateList: ArrayList<Element> = arrayListOf()) : MutableList<Element> by delegateList {
    constructor(element: Element) : this() {
        add(element)
    }

    constructor(elements: Collection<Element>) : this() {
        addAll(elements)
    }

    // attribute methods

    // filters

    /**
     * Find matching elements within this element list.
     * @param query A [Selector] query
     * @return the filtered list of elements, or an empty list if none match.
     */
    fun select(query: String): Elements {
        return Selector.select(query, this)
    }

    /**
     * Find the first Element that matches the [Selector] CSS query within this element list.
     *
     * This is effectively the same as calling `elements.select(query).first()`, but is more efficient as query
     * execution stops on the first hit.
     *
     * @param cssQuery a [Selector] query
     * @return the first matching element, or **`null`** if there is no match.
     * @see .expectFirst
     */
    fun selectFirst(cssQuery: String): Element? {
        return Selector.selectFirst(cssQuery, this)
    }

    // list-like methods
}
