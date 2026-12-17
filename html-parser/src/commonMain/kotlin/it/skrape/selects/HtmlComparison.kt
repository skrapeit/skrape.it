@file:MustUseReturnValues

package it.skrape.selects

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.LeafNode
import it.skrape.internal.parser.nodes.Node
import it.skrape.internal.parser.nodes.serializationTarget
import it.skrape.internal.parser.Parser

/** Compares this element and its contents, ignoring attribute order and the order of CSS classes. */
public fun DocElement.matchesHtml(expected: String): Boolean =
    sameNodes(listOf(element), Parser.parseFragment(expected, element.parent(), element.baseUri()))

/** Compares the children in this element's HTML context, including text and sibling order. */
public fun DocElement.matchesInnerHtml(expected: String): Boolean =
    sameNodes(element.childNodes(), Parser.parseFragment(expected, element, element.baseUri()))

private fun sameNodes(actual: List<Node>, expected: List<Node>): Boolean =
    actual.size == expected.size && actual.indices.all { actual[it].sameMarkupAs(expected[it]) }

private fun Node.sameMarkupAs(other: Node): Boolean = when {
    nodeName() != other.nodeName() -> false
    this is LeafNode && other is LeafNode -> coreValue() == other.coreValue()
    this is Element && other is Element ->
        comparableAttributes() == other.comparableAttributes() &&
            sameNodes(serializationTarget().childNodes(), other.serializationTarget().childNodes())
    else -> false
}

private fun Element.comparableAttributes(): Map<String, String> = attributes().associate { attribute ->
    val value = if (attribute.key == "class") {
        DocElement.classTokens(attribute.value).sorted().joinToString(" ")
    } else {
        attribute.value
    }
    attribute.key to value
}
