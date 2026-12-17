package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal fun HtmlTreeBuilder.createElementFor(
    startTag: Token.StartTag,
    namespace: String,
    forcePreserveCase: Boolean,
): Element {
    val attributes = startTag.attributes
    val name = startTag.name
    if (namespace != NAMESPACE_HTML) attributes?.foreign = true
    if (namespace == NAMESPACE_HTML && name == "selectedcontent") hasSelectedContent = true
    val cachedTag = tagFor(
        startTag.adjustedName(namespace), startTag.normalName, namespace,
        if (forcePreserveCase) ParseSettings.preserveCase else settings
    )

    // SEEN_SELF_CLOSE is occurrence-specific. A cached SVG/MathML tag may also appear with explicit end tags.
    val tag = if (startTag.selfClosing && namespace != NAMESPACE_HTML) cachedTag.copy() else cachedTag
    return when {
        namespace == NAMESPACE_HTML && name == "template" ->
            TemplateElement(tag, attributes, baseUri).also(doc::registerTemplate)
        tag.normalName == "form" -> FormElement(tag, null, attributes)
        else -> Element(tag, null, attributes)
    }
}

internal fun HtmlTreeBuilder.insertElementFor(startTag: Token.StartTag): Element {
    val el: Element = createElementFor(startTag, NAMESPACE_HTML, false)
    doInsertElement(el)

    if (el.tag.isEmpty()) {
        if (startTag.selfClosing) reader.diagnostics?.acknowledgeSolidus()
        pop()
    } else if (startTag.selfClosing && el.tag.isKnownTag() && el.tag.isSelfClosing()) {
        // Close the text mode before emitting the synthetic end tag.
        tokeniser.transition(TokeniserState.Data)
        tokeniser.emit(emptyEnd.reset().rename(el.tagName()))
    }
    return el
}

internal fun HtmlTreeBuilder.insertForeignElementFor(startTag: Token.StartTag, namespace: String): Element {
    val el: Element = createElementFor(startTag, namespace, true)
    doInsertElement(el)

    if (startTag.selfClosing) { // foreign els are OK to self-close
        reader.diagnostics?.acknowledgeSolidus()
        el.tag.setSeenSelfClose() // remember this is self-closing for output
        pop()
    }

    return el
}

internal fun HtmlTreeBuilder.insertEmptyElementFor(startTag: Token.StartTag): Element {
    if (startTag.selfClosing) reader.diagnostics?.acknowledgeSolidus()
    val el = createElementFor(startTag, NAMESPACE_HTML, false)
    doInsertElement(el)
    pop()
    return el
}

internal fun HtmlTreeBuilder.insertFormElement(startTag: Token.StartTag, onStack: Boolean): FormElement {
    val el = createElementFor(startTag, NAMESPACE_HTML, false) as FormElement

    if (templateModeSize() == 0) formElement = el

    doInsertElement(el)
    if (!onStack) pop()
    return el
}

internal fun HtmlTreeBuilder.doInsertElement(el: Element) {
    insertNode(el, currentElement())
    push(el)
}

private fun Token.StartTag.adjustedName(namespace: String): String = when (namespace) {
    Parser.NAMESPACE_SVG -> {
        attributes?.adjustNames(::svgAttributeName)
        svgTagName(name)
    }
    Parser.NAMESPACE_MATHML -> {
        attributes?.adjustNames { if (it == "definitionurl") "definitionURL" else it }
        name
    }
    else -> name
}
