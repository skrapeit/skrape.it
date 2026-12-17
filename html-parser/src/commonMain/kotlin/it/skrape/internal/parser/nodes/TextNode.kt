package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.util.StringUtil

internal open class TextNode(text: String) : LeafNode(text) {
    override fun nodeName(): String {
        return "#text"
    }

    /**
     * Get the text content of this text node.
     * @return Unencoded, normalised text.
     * @see TextNode.getWholeText
     */
    open fun text(): String {
        return StringUtil.normaliseWhitespace(getWholeText())
    }

    fun getWholeText(): String = coreValue()

    fun isBlank(): Boolean = StringUtil.isBlank(coreValue())

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        Entities.escape(accum, coreValue(), out, Entities.FOR_TEXT)
    }

    override fun toString(): String {
        return outerHtml()
    }

    companion object {
        fun normaliseWhitespace(text: String): String {
            return StringUtil.normaliseWhitespace(text)
        }

        internal fun lastCharIsWhitespace(sb: StringBuilder): Boolean {
            return sb.isNotEmpty() && sb[sb.length - 1] == ' '
        }
    }
}
