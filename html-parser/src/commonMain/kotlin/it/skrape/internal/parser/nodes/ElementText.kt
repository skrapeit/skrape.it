package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.nodes.TextNode.Companion.lastCharIsWhitespace
import it.skrape.internal.parser.select.NodeVisitor
import it.skrape.internal.parser.util.StringUtil

private const val WHITESPACE_ANCESTORS = 6
private val Element.separatesText: Boolean get() = isBlock() || nameIs("br")

internal fun Element.text(): String {
    // Reuse an already normalized text leaf. This also avoids retaining a second copy per link.
    val leaf = if (childNodeSize() == 1) childNode(0) else null
    if (leaf is TextNode) {
        val text = leaf.getWholeText()
        if (text.none { StringUtil.isActuallyWhitespace(it.code) || StringUtil.isInvisibleChar(it.code) }) {
            return text.trim()
        }
    }
    return buildString { TextAccumulator(this).traverse(this@text) }.trim()
}

private class TextAccumulator(private val accum: StringBuilder) : NodeVisitor {
    override fun head(
        node: Node,
        depth: Int,
    ) {
        if (node is TextNode) {
            appendNormalisedText(accum, node)
        } else if (node is Element) {
            if (accum.isNotEmpty() && node.separatesText && !lastCharIsWhitespace(accum)) {
                accum.append(' ')
            }
        }
    }

    override fun tail(node: Node, depth: Int) {
        // Separate block content from following inline text.
        if (node is Element && !node.tag.isInline) {
            val next: Node? = node.nextSibling()
            val inline = next is TextNode || next is Element && next.tag.isInline
            if (inline && !lastCharIsWhitespace(accum)) {
                accum.append(' ')
            }
        }
    }
}

// Raw text includes script and style data, but no synthetic line breaks for <br>.
internal fun Element.textContent(): String {
    val first = firstChild()
    if (first == null || this is TemplateElement) return ""
    return if (childNodeSize() == 1 && (first is DataNode || first is TextNode)) {
        first.nodeValue()
    } else {
        buildString {
            var node: Node? = first
            while (node != null) {
                if (node is DataNode || node is TextNode) append(node.nodeValue())
                // Template children are exposed for scraping but belong to a separate DOM fragment.
                node = if (node is TemplateElement) {
                    node.nextAfterSubtree(this@textContent)
                } else {
                    node.nextInTree(this@textContent)
                }
            }
        }
    }
}

internal fun Element.wholeText(): String {
    return wholeTextOf(nodeStream())
}

internal fun Element.wholeOwnText(): String {
    return wholeTextOf(childNodes().asSequence())
}

internal fun Element.ownText(): String = buildString { ownText(this) }.trim()

private fun Element.ownText(accum: StringBuilder) {
    for (i in 0 until childNodeSize()) {
        val child: Node = childNodes[i]
        if (child is TextNode) {
            appendNormalisedText(accum, child)
        } else if (child.nameIs("br") && !lastCharIsWhitespace(accum)) {
            accum.append(" ")
        }
    }
}

internal fun Element.data(): String = buildString {
    traverse { node, _ ->
        when (node) {
            is DataNode -> append(node.getWholeData())
            is Comment -> append(node.getData())
            is CDataNode -> append(node.getWholeText())
        }
    }
}

private fun wholeTextOf(nodeStream: Sequence<Node>): String {
    return nodeStream.joinToString("") { node ->
        when {
            node is TextNode -> node.getWholeText()
            node.nameIs("br") -> "\n"
            else -> ""
        }
    }
}

private fun appendNormalisedText(
    accum: StringBuilder,
    textNode: TextNode,
) {
    val text: String = textNode.getWholeText()
    if (preserveWhitespace(textNode.parentRef) || textNode is CDataNode) {
        accum.append(text)
    } else {
        StringUtil.appendNormalisedWhitespace(
            accum,
            text,
            lastCharIsWhitespace(accum),
        )
    }
}

private fun preserveWhitespace(node: Node?): Boolean {
    var element = node as? Element
    var depth = 0
    while (element != null && depth++ < WHITESPACE_ANCESTORS) {
        if (element.tag.preserveWhitespace()) return true
        element = element.parent()
    }
    return false
}
