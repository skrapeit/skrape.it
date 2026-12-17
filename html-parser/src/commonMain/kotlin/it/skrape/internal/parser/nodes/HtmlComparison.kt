package it.skrape.internal.parser.nodes

import it.skrape.internal.dom.classTokens
import it.skrape.internal.parser.Parser

internal fun Element.matchesOuterFragment(expected: String): Boolean =
    sameNodes(listOf(this), Parser.parseFragment(expected, parent(), baseUri))

internal fun Element.matchesInnerFragment(expected: String): Boolean =
    sameNodes(childNodes(), Parser.parseFragment(expected, this, baseUri))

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
        classTokens(attribute.value).sorted().joinToString(" ")
    } else {
        attribute.value
    }
    attribute.key to value
}
