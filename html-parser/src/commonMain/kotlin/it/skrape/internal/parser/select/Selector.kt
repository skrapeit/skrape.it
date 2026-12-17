package it.skrape.internal.parser.select

import it.skrape.internal.parser.helper.Validate
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.TokenQueue

/** Parse CSS queries and traverse only the requested roots. */
internal object Selector {
    /**
     * Find Elements matching the CSS query.
     *
     * @param query CSS selector
     * @param root  root element to descend into
     * @return matching elements, empty if none
     * @throws Selector.SelectorParseException (unchecked) on an invalid CSS query.
     */
    fun select(query: String, root: Element): Elements {
        Validate.notEmpty(query)
        return select(evaluatorOf(query), root)
    }

    /**
     * Find Elements matching the Evaluator.
     *
     * @param evaluator CSS Evaluator
     * @param root root (context) element to start from
     * @return matching elements, empty if none
     */
    fun select(evaluator: Evaluator, root: Element): Elements {
        return Collector.collect(evaluator, root)
    }

    /**
     * Finds a Stream of elements matching the evaluator.
     *
     * @param evaluator CSS selector
     * @param root root element to descend into
     * @return matching elements, empty if none
     */
    fun selectStream(evaluator: Evaluator, root: Element): Sequence<Element> {
        return Collector.stream(evaluator, root)
    }

    /**
     * Find elements matching the query, across multiple roots. Elements will be deduplicated (in the case of
     * overlapping hierarchies).
     *
     * @param query CSS selector
     * @param roots root elements to descend into
     * @return matching elements, empty if none
     */
    fun select(query: String, roots: Iterable<Element>): Elements {
        Validate.notEmpty(query)
        val evaluator = evaluatorOf(query)
        val elements = Elements()
        val seenElements: HashSet<Element?> = HashSet() // dedupe elements by identity, as .equals is ==

        for (root in roots) {
            selectStream(evaluator, root)
                .filter(seenElements::add)
                .forEach(elements::add)
        }

        return elements
    }

    /**
     * Find the first element matching the query, across multiple roots.
     *
     * @param cssQuery CSS selector
     * @param roots root elements to descend into
     * @return the first matching element, or `null` if none
     */
    fun selectFirst(cssQuery: String, roots: Iterable<Element>): Element? {
        Validate.notEmpty(cssQuery)
        val evaluator = evaluatorOf(cssQuery)

        for (root in roots) {
            val first = Collector.findFirst(evaluator, root)
            if (first != null) return first
        }

        return null
    }

    /**
     * Given a CSS identifier (such as a tag, ID, or class), escape any CSS special characters
     * that would otherwise not be valid in a selector.
     *
     * [Serialize an identifier](https://www.w3.org/TR/cssom-1/#serialize-an-identifier)
     */
    fun escapeCssIdentifier(input: String): String = TokenQueue.escapeCssIdentifier(input)

    /**
     * Parse a CSS query into an Evaluator. If you are evaluating the same query repeatedly, it may be more efficient to
     * parse it once and reuse the Evaluator.
     *
     * @param css CSS query
     * @return Evaluator
     * @see Selector selector query syntax
     * @throws Selector.SelectorParseException if the CSS query is invalid
     */
    fun evaluatorOf(css: String): Evaluator {
        return QueryParser.parse(css)
    }

    class SelectorParseException : IllegalStateException {
        constructor(msg: String?) : super(msg)
        constructor(cause: Throwable?, msg: String?) : super(msg, cause)
    }
}
