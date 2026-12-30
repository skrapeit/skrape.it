package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.*

internal object Collector {
    fun collect(evaluator: Evaluator, root: Element): List<Element> =
        stream(evaluator, root).toList().also { evaluator.reset() }

    fun stream(evaluator: Evaluator, root: Element, descendantsOnly: Boolean = false): Sequence<Element> {
        val candidates = if (evaluator.selectsText) {
            root.nodeStream().mapNotNull { it.asElementView() }
        } else root.stream()
        val scope = if (descendantsOnly) candidates.drop(1) else candidates
        return Sequence {
            evaluator.reset()
            scope.filter { evaluator.matches(root, it) }.iterator()
        }
    }

    fun findFirst(evaluator: Evaluator, root: Element): Element? =
        stream(evaluator, root).firstOrNull().also { evaluator.reset() }
}

internal fun Node.asElementView(): Element? = when (this) {
    is Element -> this
    is TextNode -> parentRef?.let { PseudoTextElement(it, this) }
    else -> null
}
