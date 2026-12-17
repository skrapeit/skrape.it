package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable

/**
 * An XML Declaration. Includes support for treating the declaration contents as pseudo‑attributes.
 *
 * @param name           name of the declaration
 * @param isDeclaration  true if a declaration (first char `!`), false for a processing instruction (first char `?`)
 */
internal class XmlDeclaration(name: String, private val isDeclaration: Boolean) : LeafNode(name) {
    override fun nodeName(): String {
        return "#declaration"
    }

    /**
     * Get the name of this declaration.
     * @return name of this declaration.
     */
    fun name(): String {
        return coreValue()
    }

    private fun getWholeDeclaration(accum: QuietAppendable, out: Document.OutputSettings) {
        for (attribute in attributes()) {
            val key: String = attribute.key
            val value: String = attribute.value
            if (key != nodeName()) { // skips coreValue (name)
                accum.append(' ')
                // basically like Attribute, but skip empty vals in XML
                accum.append(key)
                if (value.isNotEmpty()) {
                    accum.append("=\"")
                    Entities.escape(accum, value, out, Entities.FOR_ATTRIBUTE)
                    accum.append('"')
                }
            }
        }
    }

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        accum
            .append("<")
            .append(if (isDeclaration) "!" else "?")
            .append(coreValue())
        getWholeDeclaration(accum, out)
        accum
            .append(if (isDeclaration) "" else "?")
            .append(">")
    }

    override fun outerHtmlTail(accum: QuietAppendable, out: Document.OutputSettings) {
    }

    override fun toString(): String {
        return outerHtml()
    }
}
