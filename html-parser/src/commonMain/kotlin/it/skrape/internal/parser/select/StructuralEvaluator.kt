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

    /** Each relative selector chooses its own search area, including in comma-separated groups. */
    class Has(evaluator: Evaluator, private val following: Boolean) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            if (node !is Element) return false
            val candidates = if (following) {
                generateSequence(node.nextElementSibling()) { it.nextElementSibling() }.flatMap { it.nodeStream() }
            } else {
                node.nodeStream().drop(1)
            }
            val includeText = evaluator.selectsText
            return candidates.any { candidate ->
                if (includeText && candidate is TextNode) {
                    candidate.asElementView()?.let { evaluator.matches(node, it) } == true
                } else {
                    evaluator.matches(node, candidate)
                }
            }
        }

        override fun cost(): Int = SUBTREE_COST * evaluator.cost()
    }

    /** Implements the :is(sub-query) pseudo-selector  */
    internal class Is(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override val selectsText: Boolean get() = evaluator.selectsText
        override fun evaluateMatch(root: Element, node: Node): Boolean = evaluator.matches(root, node)

        override fun cost(): Int = 2 + evaluator.cost()
    }

    class Not(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean = !memoMatches(root, node)

        override fun cost(): Int = 2 + evaluator.cost()
    }

    class Ancestor(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            var candidate = node
            while (candidate !== root) {
                candidate = candidate.parent() ?: break
                if (memoMatches(root, candidate)) return true
            }
            return false
        }

        override fun cost(): Int = ANCESTOR_COST * evaluator.cost()
    }

    /** Test a chain of child combinators from right to left, without walking above the query root. */
    class ImmediateParentRun(first: Evaluator) : StructuralEvaluator(first) {
        private val chain = mutableListOf(first)

        fun add(next: Evaluator) {
            chain.add(next)
        }

        override fun evaluateMatch(root: Element, node: Node): Boolean {
            var candidate: Node? = node
            return chain.indices.reversed().all { index ->
                val current = candidate ?: return@all false
                candidate = if (current === root) null else current.parent()
                chain[index].matches(root, current)
            }
        }

        override val selectsText: Boolean get() = chain.last().selectsText
        override fun wantsNodes(): Boolean = chain.any { it.wantsNodes() }
        override fun cost(): Int = 2 + chain.sumOf { it.cost() }
        override fun reset() = chain.forEach { it.reset() }
    }

    class PreviousSibling(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        // matches any previous sibling, so can be same in Element only or wantsNodes context
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            var sibling = if (root === node) null else node.firstSibling()
            while (sibling != null && sibling !== node) {
                if (memoMatches(root, sibling)) return true
                sibling = sibling.nextElementSibling()
            }
            return false
        }

        override fun cost(): Int = SIBLING_COST * evaluator.cost()
    }

    internal class ImmediatePreviousSibling(evaluator: Evaluator) : StructuralEvaluator(evaluator) {
        override fun evaluateMatch(root: Element, node: Node): Boolean {
            if (root === node) return false
            val prev = if (wantsNodes()) node.previousSibling() else node.previousElementSibling()
            return prev != null && memoMatches(root, prev)
        }

        override fun cost(): Int = 2 + evaluator.cost()
    }

    private companion object {
        const val SUBTREE_COST = 10
        const val ANCESTOR_COST = 8
        const val SIBLING_COST = 3
    }
}
