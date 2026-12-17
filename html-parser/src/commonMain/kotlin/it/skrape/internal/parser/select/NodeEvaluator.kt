package it.skrape.internal.parser.select

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.LeafNode
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.util.StringUtil.normaliseWhitespace

internal sealed class NodeEvaluator : Evaluator {
    override fun matches(root: Element, element: Element): Boolean = evaluateMatch(element)

    override fun matches(root: Element, leafNode: LeafNode): Boolean = evaluateMatch(leafNode)

    protected abstract fun evaluateMatch(node: Node): Boolean

    override fun wantsNodes(): Boolean = true

    class InstanceType(private val type: kotlin.reflect.KClass<out Node>) : NodeEvaluator() {
        override fun evaluateMatch(node: Node): Boolean = type.isInstance(node)

        override fun cost(): Int = 1
    }

    class ContainsValue(searchText: String) : NodeEvaluator() {
        private val searchText: String = normaliseWhitespace(searchText).lowercase()

        override fun evaluateMatch(node: Node): Boolean = node.nodeValue().lowercase().contains(searchText)

        override fun cost(): Int = 6
    }

    /**
     * Matches nodes with no value or only whitespace.
     */
    object BlankValue : NodeEvaluator() {
        override fun evaluateMatch(node: Node): Boolean = StringUtil.isBlank(node.nodeValue())

        override fun cost(): Int = 4
    }

    class MatchesValue(private val pattern: Regex) : NodeEvaluator() {
        override fun evaluateMatch(node: Node): Boolean = pattern.containsMatchIn(node.nodeValue())

        override fun cost(): Int = 8
    }
}
