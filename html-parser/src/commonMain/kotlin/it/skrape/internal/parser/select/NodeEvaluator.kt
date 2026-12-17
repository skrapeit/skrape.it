package it.skrape.internal.parser.select

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.LeafNode
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.util.Normalizer.lowerCase
import it.skrape.internal.parser.util.StringUtil.normaliseWhitespace

internal abstract class NodeEvaluator protected constructor() : Evaluator() {
    override fun matches(root: Element, element: Element): Boolean {
        return evaluateMatch(element)
    }

    override fun matches(root: Element, leafNode: LeafNode): Boolean {
        return evaluateMatch(leafNode)
    }

    protected abstract fun evaluateMatch(node: Node): Boolean

    override fun wantsNodes(): Boolean {
        return true
    }

    class InstanceType(
        val type: kotlin.reflect.KClass<out Node>,
        val selector: String
    ) : NodeEvaluator() {
        override fun evaluateMatch(node: Node): Boolean {
            return type.isInstance(node)
        }

        override fun cost(): Int {
            return 1
        }
    }

    class ContainsValue(searchText: String) : NodeEvaluator() {
        private val searchText: String = lowerCase(normaliseWhitespace(searchText))

        override fun evaluateMatch(node: Node): Boolean {
            return lowerCase(node.nodeValue()).contains(searchText)
        }

        override fun cost(): Int {
            return 6
        }
    }

    /**
     * Matches nodes with no value or only whitespace.
     */
    class BlankValue : NodeEvaluator() {
        override fun evaluateMatch(node: Node): Boolean {
            return StringUtil.isBlank(node.nodeValue())
        }

        override fun cost(): Int {
            return 4
        }
    }

    class MatchesValue(private val pattern: Regex) : NodeEvaluator() {
        override fun evaluateMatch(node: Node): Boolean {
            return pattern.find(node.nodeValue()) != null
        }

        override fun cost(): Int {
            return 8
        }
    }
}
