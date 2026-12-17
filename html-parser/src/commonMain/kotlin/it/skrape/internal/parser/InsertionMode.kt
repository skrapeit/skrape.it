package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.process(token: Token, state: HtmlTreeBuilderState): Boolean = state.process(token, this)

internal fun HtmlTreeBuilder.transition(state: HtmlTreeBuilderState) {
    this.state = state
}

internal fun HtmlTreeBuilder.markInsertionMode() {
    originalState = state
}

internal fun HtmlTreeBuilder.restoreInsertionMode() {
    state = checkNotNull(originalState)
}

internal fun HtmlTreeBuilder.resetInsertionMode(): Boolean {
    val previous = state
    state = insertionMode()
    return state != previous
}

private fun HtmlTreeBuilder.insertionMode(): HtmlTreeBuilderState {
    for (index in openElements.indices.reversed()) {
        val last = index == 0
        val node = if (last) contextElement ?: openElements[index] else openElements[index]
        if (node.tag.namespace != NAMESPACE_HTML) continue
        insertionModeFor(node.normalName(), last)?.let { return it }
    }
    return HtmlTreeBuilderState.InBody
}

private fun HtmlTreeBuilder.insertionModeFor(name: String, last: Boolean): HtmlTreeBuilderState? = when (name) {
    "td", "th" -> if (last) null else HtmlTreeBuilderState.InCell
    "head" -> if (last) null else HtmlTreeBuilderState.InHead
    "template" -> checkNotNull(currentTemplateMode()) { "Missing template insertion mode" }
    "html" -> if (headElement == null) HtmlTreeBuilderState.BeforeHead else HtmlTreeBuilderState.AfterHead
    "body" -> HtmlTreeBuilderState.InBody
    "frameset" -> HtmlTreeBuilderState.InFrameset
    else -> tableInsertionMode(name)
}

private fun HtmlTreeBuilder.tableInsertionMode(name: String): HtmlTreeBuilderState? = when (name) {
    "tr" -> HtmlTreeBuilderState.InRow
    "tbody", "thead", "tfoot" -> HtmlTreeBuilderState.InTableBody
    "caption" -> HtmlTreeBuilderState.InCaption
    "colgroup" -> HtmlTreeBuilderState.InColumnGroup
    "table" -> HtmlTreeBuilderState.InTable
    else -> null
}

internal fun HtmlTreeBuilder.finishTemplates() {
    // Iterative EOF recovery. A fragment's synthetic context is not an open template.
    val stack = openElements
    val outermost = stack.indexOfFirst { it is TemplateElement }
    if (outermost < 0) return
    while (stack.size > outermost) {
        if (pop() is TemplateElement) {
            clearFormattingElementsToLastMarker()
            popTemplateMode()
        }
    }
    resetInsertionMode()
}
