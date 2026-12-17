package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.Attributes
import it.skrape.internal.parser.nodes.Document
import it.skrape.internal.parser.nodes.Element

/** A bounded synchronous insertion hook. The library never interprets script text itself. */
internal class ScriptHost(private val handler: (Document, Element) -> String?) {
    // The formatting list uses the original tokens even after the host mutates the DOM.
    val attributes = mutableMapOf<Element, Attributes>()
    private var callsLeft = 64
    private var charsLeft = 1_048_576

    fun remember(element: Element) {
        attributes[element] = element.attributes().clone()
    }

    fun run(document: Document, script: Element, reader: CharacterReader) {
        require(--callsLeft >= 0) { "Script callback limit exceeded" }
        val markup = handler(document, script) ?: return
        if (markup.isEmpty()) return
        require(markup.length <= charsLeft) { "Script insertion limit exceeded" }
        charsLeft -= markup.length
        reader.insertMarkup(markup)
    }
}
