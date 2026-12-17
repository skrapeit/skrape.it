package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.*

/**
 * Base structural evaluator.
 */
internal sealed class StructuralEvaluator(protected val evaluator: Evaluator) : Evaluator {
    override fun wantsNodes(): Boolean = evaluator.wantsNodes()

    private val rootMemo = HashMap<Node, HashMap<Node, Boolean>>()

    protected fun memoMatches(root: Element, element: Node): Boolean {
        val memo = rootMemo.getOrPut(root) { HashMap() }
        return memo.getOrPut(element) { evaluator.matches(root, element) }
    }

    override fun reset() {
        rootMemo.clear()
        evaluator.reset()
    }

    override fun matches(root: Element, element: Element): Boolean = evaluateMatch(root, element)

    override fun matches(root: Element, leafNode: LeafNode): Boolean = evaluateMatch(root, leafNode)

    abstract fun evaluateMatch(root: Element, node: Node): Boolean

    internal object Root : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = root === element

        override fun cost(): Int = 1
    }

    internal class Has(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        private val checkSiblings = evalWantsSiblings(evaluator) // evaluating against siblings (or children)

        override fun matches(root: Element, element: Element): Boolean {
            if (checkSiblings) { // evaluating against siblings
                var sib = element.firstElementSibling()
                while (sib != null) {
                    if (sib !== element && evaluator.matches(element, sib)) { // don't match against self
                        return true
                    }
                    sib = sib.nextElementSibling()
                }
            }
            return element.nodeStream().any { node -> node !== element && evaluator.matches(element, node) }
        }

        override fun evaluateMatch(root: Element, node: Node): Boolean {
            return false // unused; :has(::comment)) goes via implicit root combinator
        }

        private fun evalWantsSiblings(eval: Evaluator): Boolean =
            eval is CombiningEvaluator &&
                eval.evaluators.any { it is PreviousSibling || it is ImmediatePreviousSibling }

        override fun cost(): Int = 10 * evaluator.cost()
    }

    /** Implements the :is(sub-query) pseudo-selector  */
    internal class Is(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean = evaluator.matches(root, node)

        override fun cost(): Int = 2 + evaluator.cost()
    }

    class Not(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean = !memoMatches(root, node)

        override fun cost(): Int = 2 + evaluator.cost()
    }

    /**
     * Any Ancestor (i.e., ascending parent chain.).
     */
    class Ancestor(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            if (root === node) return false
            var parent = node.parent()
            while (parent != null) {
                if (memoMatches(root, parent)) return true
                if (parent === root) break
                parent = parent.parent()
            }
            return false
        }

        override fun cost(): Int = 8 * evaluator.cost()
    }

    /** Test a chain of child combinators from right to left, without walking above the query root. */
    class ImmediateParentRun(first: Evaluator) : StructuralEvaluator(first) {
        private val chain = mutableListOf(first)

        fun add(next: Evaluator) {
            chain.add(next)
        }

        override fun evaluateMatch(root: Element, node: Node): Boolean {
            var candidate = node
            for (index in chain.indices.reversed()) {
                if (!chain[index].matches(root, candidate)) return false
                if (index == 0) break
                if (candidate === root) return false
                candidate = candidate.parent() ?: return false
            }
            return true
        }

        override fun wantsNodes(): Boolean = chain.any { it.wantsNodes() }
        override fun cost(): Int = 2 + chain.sumOf { it.cost() }
        override fun reset() = chain.forEach { it.reset() }
    }

    class PreviousSibling(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        // matches any previous sibling, so can be same in Element only or wantsNodes context
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            if (root === node) return false
            var sibling = node.firstSibling()
            while (sibling != null) {
                if (sibling === node) break
                if (memoMatches(root, sibling)) return true
                sibling = sibling.nextElementSibling()
            }
            return false
        }

        override fun cost(): Int = 3 * evaluator.cost()
    }

    internal class ImmediatePreviousSibling(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            if (root === node) return false
            val prev = if (wantsNodes()) node.previousSibling() else node.previousElementSibling()
            return prev != null && memoMatches(root, prev)
        }

        override fun cost(): Int = 2 + evaluator.cost()
    }
}
