package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.clearStackToTableContext() {
    clearStackToContext("table", "template")
}

internal fun HtmlTreeBuilder.clearStackToTableBodyContext() {
    clearStackToContext("tbody", "tfoot", "thead", "template")
}

internal fun HtmlTreeBuilder.clearStackToTableRowContext() {
    clearStackToContext("tr", "template")
}

private fun HtmlTreeBuilder.clearStackToContext(vararg nodeNames: String) {
    while (openElements.isNotEmpty()) {
        val next = openElements.last()
        if (next.tag.namespace == NAMESPACE_HTML &&
            (next.nameIs("html") || next.normalName() in nodeNames)
        ) return
        pop()
    }
}

internal fun HtmlTreeBuilder.resetPendingTableCharacters() {
    pendingTableCharacters.clear()
}

internal val HtmlTreeBuilder.tableCharacters: List<Token.Character> get() = pendingTableCharacters

internal fun HtmlTreeBuilder.addPendingTableCharacters(c: Token.Character) {
    // make a copy of the token to maintain its state (as Tokens are otherwise reset)
    val copy: Token.Character = Token.Character(c)
    pendingTableCharacters.add(copy)
}
