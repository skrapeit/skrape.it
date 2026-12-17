package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.LeafNode
import it.skrape.internal.parser.nodes.PseudoTextElement

/** Test cheaper conditions first and keep equal-cost predicates in their original order. */
internal sealed class CombiningEvaluator(left: Evaluator, right: Evaluator) : Evaluator {
    protected val evaluators: List<Evaluator>
        field = mutableListOf(left, right).apply { sortBy { it.cost() } }

    fun add(condition: Evaluator) {
        val index = evaluators.indexOfFirst { it.cost() > condition.cost() }
        if (index < 0) evaluators.add(condition) else evaluators.add(index, condition)
    }

    override val selectsText: Boolean get() = evaluators.any { it.selectsText }
    override fun reset() = evaluators.forEach { it.reset() }
    override fun cost(): Int = evaluators.sumOf { it.cost() }
    override fun wantsNodes(): Boolean = evaluators.any { it.wantsNodes() }

    class And(left: Evaluator, right: Evaluator) : CombiningEvaluator(left, right) {
        override fun matches(root: Element, element: Element): Boolean = evaluators.all { it.matches(root, element) }
        override fun matches(root: Element, leafNode: LeafNode): Boolean = evaluators.all { it.matches(root, leafNode) }
    }

    class Or(left: Evaluator, right: Evaluator) : CombiningEvaluator(left, right) {
        override fun matches(root: Element, element: Element): Boolean = evaluators.any {
            (element !is PseudoTextElement || it.selectsText) && it.matches(root, element)
        }
        override fun matches(root: Element, leafNode: LeafNode): Boolean = evaluators.any { it.matches(root, leafNode) }
    }
}
