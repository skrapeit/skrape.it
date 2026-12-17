package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.*

internal object Collector {
    fun collect(evaluator: Evaluator, root: Element): Elements =
        stream(evaluator, root).toCollection(Elements()).also { evaluator.reset() }

    fun stream(evaluator: Evaluator, root: Element, descendantsOnly: Boolean = false): Sequence<Element> {
        evaluator.reset()
        val candidates = if (evaluator.selectsText) {
            root.nodeStream().mapNotNull { it.asElementView() }
        } else root.stream()
        val scope = if (descendantsOnly) candidates.drop(1) else candidates
        return scope.filter { evaluator.matches(root, it) }
    }

    fun findFirst(evaluator: Evaluator, root: Element): Element? =
        stream(evaluator, root).firstOrNull().also { evaluator.reset() }
}

internal fun Node.asElementView(): Element? = when (this) {
    is Element -> this
    is TextNode -> parentRef?.let { PseudoTextElement(it, this) }
    else -> null
}
