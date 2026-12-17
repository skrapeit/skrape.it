package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.Element

internal object Collector {
    fun collect(evaluator: Evaluator, root: Element): Elements =
        stream(evaluator, root).toCollection(Elements()).also { evaluator.reset() }

    fun stream(evaluator: Evaluator, root: Element): Sequence<Element> {
        evaluator.reset()
        return root.stream().filter { evaluator.matches(root, it) }
    }

    fun findFirst(evaluator: Evaluator, root: Element): Element? =
        stream(evaluator, root).firstOrNull().also { evaluator.reset() }
}
