package it.skrape.internal.parser

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.nodes.*

internal fun TreeBuilder.parse(input: String, baseUri: String, parser: Parser): Document {
    initialiseParse(input, baseUri, parser)
    runParser()
    return doc
}

internal fun TreeBuilder.parseFragment(
    inputFragment: String,
    context: Element?,
    baseUri: String,
    parser: Parser,
): List<Node> {
    initialiseParse(inputFragment, baseUri, parser)
    initialiseParseFragment(context)
    runParser()
    return completeParseFragment()
}

internal fun TreeBuilder.runParser() {
    try {
        val tokens = tokeniser
        do {
            val token = tokens.read()
            currentToken = token
            process(token)
            if (token is Token.StartTag && token.selfClosing) reader.diagnostics?.checkSolidus()
            // Other tokens reset on creation. Text can span multiple reads.
            if (token is Token.Character) token.reset()
        } while (token !is Token.EOF)

        // Closing a select may still populate selectedcontent. XML also unwinds namespaces.
        while (openElements.isNotEmpty()) pop()
    } finally {
        completeParse()
    }
}

internal fun TreeBuilder.push(element: Element) {
    openElements.add(element)
}

internal fun TreeBuilder.currentElement(): Element = openElements.lastOrNull() ?: doc

internal fun TreeBuilder.currentElementIs(name: String?, namespace: String = NAMESPACE_HTML): Boolean =
    openElements.lastOrNull()?.elementIs(name, namespace) == true

internal fun TreeBuilder.tagFor(tagName: String, normalName: String, namespace: String, settings: ParseSettings): Tag {
    return tagSet.valueOf(tagName, normalName, namespace, settings.preserveTagCase)
}

internal fun TreeBuilder.tagFor(token: Token.Tag): Tag {
    return tagSet.valueOf(token.name, token.normalName, defaultNamespace, settings.preserveTagCase)
}
