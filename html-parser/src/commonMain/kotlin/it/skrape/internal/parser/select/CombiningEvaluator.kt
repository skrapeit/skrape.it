package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.LeafNode
import it.skrape.internal.parser.nodes.PseudoTextElement

/** Test cheaper conditions first and keep equal-cost predicates in their original order. */
internal sealed class CombiningEvaluator(left: Evaluator, right: Evaluator) : Evaluator {
    private val conditions = mutableListOf(left, right).apply { sortBy { it.cost() } }
    val evaluators: List<Evaluator> get() = conditions

    fun add(condition: Evaluator) {
        val index = conditions.indexOfFirst { it.cost() > condition.cost() }
        if (index < 0) conditions.add(condition) else conditions.add(index, condition)
    }

    override val selectsText: Boolean get() = conditions.any { it.selectsText }
    override fun reset() = conditions.forEach { it.reset() }
    override fun cost(): Int = conditions.sumOf { it.cost() }
    override fun wantsNodes(): Boolean = conditions.any { it.wantsNodes() }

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
