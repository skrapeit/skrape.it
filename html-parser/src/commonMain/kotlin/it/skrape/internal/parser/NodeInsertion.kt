package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilderState.Constants.InTableFoster
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.util.StringUtil

internal fun HtmlTreeBuilder.insertCommentNode(token: Token.Comment): Boolean {
    insertMetadata(Comment(token.getData()))
    return true
}

internal fun HtmlTreeBuilder.insertMetadata(node: Node) {
    val parent = when (state) {
        HtmlTreeBuilderState.AfterBody -> openElements.firstOrNull() ?: doc
        HtmlTreeBuilderState.AfterAfterBody, HtmlTreeBuilderState.AfterAfterFrameset -> doc
        else -> currentElement()
    }
    parent.insertionTarget().appendChild(node)
}

internal fun HtmlTreeBuilder.insertCharacterNode(token: Token.Character, replace: Boolean = false) {
    token.normalizeNulls(replace)
    insertCharacterToElement(token, currentElement())
}

internal fun HtmlTreeBuilder.insertCharacterToElement(token: Token.Character, element: Element) {
    val data = token.getData()
    val node = when {
        token is Token.CData -> CDataNode(data)
        element.tag.has(Tag.DATA) -> DataNode(data)
        else -> TextNode(data)
    }
    insertNode(node, element)
}

internal fun HtmlTreeBuilder.processWithFosterParenting(token: Token) {
    val previous = isFosterInserts
    isFosterInserts = true
    try {
        process(token, HtmlTreeBuilderState.InBody)
    } finally {
        isFosterInserts = previous
    }
}

internal fun HtmlTreeBuilder.insertNode(node: Node, target: Element) {
    if (isFosterInserts && target.tag.namespace == NAMESPACE_HTML &&
        StringUtil.inSorted(target.normalName(), InTableFoster)
    ) {
        insertInFosterParent(node)
    } else {
        target.insertionTarget().appendChild(node)
    }
}

// https://html.spec.whatwg.org/multipage/parsing.html#appropriate-place-for-inserting-a-node
internal fun HtmlTreeBuilder.insertInFosterParent(inNode: Node) {
    val index = openElements.indexOfLast {
        it.elementIs("template", NAMESPACE_HTML) || it.elementIs("table", NAMESPACE_HTML)
    }
    val ancestor = openElements.getOrNull(index)
    when {
        ancestor == null -> openElements.first().appendChild(inNode)
        ancestor.elementIs("template", NAMESPACE_HTML) -> ancestor.insertionTarget().appendChild(inNode)
        ancestor.parent() is Document -> Unit
        ancestor.parent() != null -> ancestor.before(inNode)
        else -> openElements[(index - 1).coerceAtLeast(0)].insertionTarget().appendChild(inNode)
    }
}
