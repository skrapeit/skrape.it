package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

// https://html.spec.whatwg.org/multipage/parsing.html#has-an-element-in-the-specific-scope
private inline fun HtmlTreeBuilder.inSpecificScope(boundaries: Set<String>, isTarget: (String) -> Boolean): Boolean {
    val stack = openElements
    for (index in stack.indices.reversed()) {
        val element = stack[index]
        val name = element.normalName()
        val namespace = element.tag.namespace
        if (namespace == NAMESPACE_HTML && isTarget(name)) return true
        val boundary = when (namespace) {
            NAMESPACE_HTML -> name in boundaries
            Parser.NAMESPACE_MATHML -> boundaries !== TagSearchTableScope && name in TagSearchInScopeMath
            Parser.NAMESPACE_SVG -> boundaries !== TagSearchTableScope && name in TagSearchInScopeSvg
            else -> false
        }
        if (boundary) break
    }
    return false
}

internal fun HtmlTreeBuilder.inScope(targetNames: Array<String>): Boolean =
    inSpecificScope(TagsSearchInScope) { it in targetNames }

internal fun HtmlTreeBuilder.inScope(targetName: String): Boolean =
    inSpecificScope(TagsSearchInScope) { it == targetName }

internal fun HtmlTreeBuilder.inListItemScope(targetName: String): Boolean =
    inSpecificScope(TagSearchList) { it == targetName }

internal fun HtmlTreeBuilder.inButtonScope(targetName: String): Boolean =
    inSpecificScope(TagSearchButton) { it == targetName }

internal fun HtmlTreeBuilder.inTableScope(targetName: String): Boolean =
    inSpecificScope(TagSearchTableScope) { it == targetName }

internal fun HtmlTreeBuilder.generateImpliedEndTags(excludeTag: String?) {
    while (true) {
        val current = currentElement()
        if (current.normalName() !in TagSearchEndTags || current.elementIs(excludeTag, NAMESPACE_HTML)) return
        pop()
    }
}

internal fun HtmlTreeBuilder.generateImpliedEndTags(thorough: Boolean = false) {
    val implied = if (thorough) TagThoroughSearchEndTags else TagSearchEndTags
    while (currentElement().tag.namespace == NAMESPACE_HTML && currentElement().normalName() in implied) pop()
}

internal fun HtmlTreeBuilder.closeElement(name: String) {
    generateImpliedEndTags(name)

    popStackToClose(name)
}

private val TagsSearchInScope = setOf( // a particular element in scope
    "applet", "caption", "html", "marquee", "object", "select", "table", "td", "template", "th"
)

// math and svg namespaces for particular element in scope
private val TagSearchInScopeMath: Array<String> = arrayOf(
    "annotation-xml", "mi", "mn", "mo", "ms", "mtext"
)
private val TagSearchInScopeSvg: Array<String> = arrayOf(
    "desc", "foreignobject", "title"
)
private val TagSearchList = TagsSearchInScope + setOf("ol", "ul")
private val TagSearchButton = TagsSearchInScope + "button"
private val TagSearchTableScope = setOf("html", "table", "template")
private val TagSearchEndTags =
    setOf("dd", "dt", "li", "optgroup", "option", "p", "rb", "rp", "rt", "rtc")
private val TagThoroughSearchEndTags = setOf(
    "caption", "colgroup", "dd", "dt", "li", "optgroup", "option", "p", "rb",
    "rp", "rt", "rtc", "tbody", "td", "tfoot", "th", "thead", "tr",
)
