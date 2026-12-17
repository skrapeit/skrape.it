package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.Element

/** Ordered matches, also used as roots for a nested query. */
internal class Elements(items: ArrayList<Element> = arrayListOf()) : MutableList<Element> by items {
    constructor(element: Element) : this() {
        add(element)
    }
    constructor(elements: Collection<Element>) : this(ArrayList(elements))

    fun select(query: String): Elements = Selector.select(query, this)
}
