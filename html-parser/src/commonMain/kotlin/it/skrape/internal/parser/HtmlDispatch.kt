package it.skrape.internal.parser

import it.skrape.internal.parser.HtmlTreeBuilder.Companion.isHtmlIntegration
import it.skrape.internal.parser.HtmlTreeBuilder.Companion.isMathmlTextIntegration
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.selectContext(): Boolean = contextElement?.elementIs("select", NAMESPACE_HTML) == true

internal fun HtmlTreeBuilder.adjustedCurrentElement(): Element =
    if (openElements.size == 1) contextElement ?: currentElement() else currentElement()

internal fun HtmlTreeBuilder.runScript(script: Element) {
    val active = host ?: return
    if (isFragmentParsing || templateModes.isNotEmpty() || (!active.externalScripts && script.hasAttr("src"))) return
    active.run(doc, script, reader)
}

internal fun HtmlTreeBuilder.ignoreNextLineFeed() {
    skipInitialLf = true
}

internal fun HtmlTreeBuilder.useCurrentOrForeignInsert(token: Token): Boolean {
    if (openElements.isEmpty() || token is Token.EOF) return true
    val current = adjustedCurrentElement()
    val namespace = current.tag.namespace
    return when {
        namespace == NAMESPACE_HTML -> true
        token is Token.Character -> isMathmlTextIntegration(current) || isHtmlIntegration(current)
        token !is Token.StartTag -> false
        isMathmlTextIntegration(current) -> token.normalName != "mglyph" && token.normalName != "malignmark"
        namespace == Parser.NAMESPACE_MATHML &&
            current.nameIs("annotation-xml") && token.normalName == "svg" -> true
        else -> isHtmlIntegration(current)
    }
}

internal fun HtmlTreeBuilder.skipLeadingLineFeed(token: Token): Boolean {
    val skip = skipInitialLf
    skipInitialLf = false
    if (skip && token is Token.Character && token.getData().startsWith('\n')) {
        val rest = token.getData().substring(1)
        token.data(rest)
        return rest.isEmpty()
    }
    return false
}

internal fun fragmentState(name: String, scripting: Boolean): TokeniserState = when (name) {
    "title", "textarea" -> TokeniserState.Rcdata
    "style", "xmp", "iframe", "noembed", "noframes" -> TokeniserState.Rawtext
    "noscript" -> if (scripting) TokeniserState.Rawtext else TokeniserState.Data
    "script" -> TokeniserState.ScriptData
    "plaintext" -> TokeniserState.PLAINTEXT
    else -> TokeniserState.Data
}
