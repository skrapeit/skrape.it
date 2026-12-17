package it.skrape.internal.parser.select

import it.skrape.internal.parser.TokenQueue
import it.skrape.internal.parser.nodes.Element

/** Parse each query once, even when it is evaluated against several roots. */
internal object Selector {
    fun select(query: String, root: Element): Elements = Collector.collect(QueryParser.parse(query), root)

    fun select(query: String, roots: Iterable<Element>): Elements {
        val evaluator = QueryParser.parse(query)
        val seen = hashSetOf<Element>()
        val matches = Elements()
        for (root in roots) Collector.stream(evaluator, root).filterTo(matches, seen::add)
        return matches
    }

    /** Siblings share the same query scope. Only descendants can appear in the results. */
    fun descendants(query: String, root: Element): Sequence<Element> {
        val evaluator = QueryParser.parse(query)
        return root.stream().drop(1).filter { evaluator.matches(root, it) }
    }

    fun escapeCssIdentifier(input: String): String = TokenQueue.escapeCssIdentifier(input)

    class SelectorParseException(message: String?, cause: Throwable? = null) : IllegalStateException(message, cause)
}
