package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.isXmlName
import it.skrape.internal.parser.text.binarySearch

/**
 * A single key + value attribute. (Only used for presentation.)
 */

internal class Attribute internal constructor(key: String, rawValue: String?, foreign: Boolean) {
    constructor(key: String, rawValue: String?) : this(key, rawValue, false)

    /** HTML foreign-attribute adjustment preserves the qualified key for CSS and serialization. */
    val namespaceUri: String? = if (!foreign) null else when (key) {
        "xlink:actuate", "xlink:arcrole", "xlink:href", "xlink:role", "xlink:show", "xlink:title", "xlink:type" ->
            "http://www.w3.org/1999/xlink"
        "xml:lang", "xml:space" -> "http://www.w3.org/XML/1998/namespace"
        "xmlns", "xmlns:xlink" -> "http://www.w3.org/2000/xmlns/"
        else -> null
    }

    val localName: String get() = if (namespaceUri == null) key else key.substringAfter(':')

    val key: String = key.also { require(it.isNotEmpty()) { "Empty attribute name" } }
    val value: String = rawValue.orEmpty()

    companion object {
        private val booleanAttributes =
            arrayOf(
                "allowfullscreen",
                "async",
                "autofocus",
                "checked",
                "compact",
                "declare",
                "default",
                "defer",
                "disabled",
                "formnovalidate",
                "hidden",
                "inert",
                "ismap",
                "itemscope",
                "multiple",
                "muted",
                "nohref",
                "noresize",
                "noshade",
                "novalidate",
                "nowrap",
                "open",
                "readonly",
                "required",
                "reversed",
                "seamless",
                "selected",
                "sortable",
                "truespeed",
                "typemustmatch",
            )

        fun htmlNoValidate(key: String, value: String?, accum: Appendable, out: Document.OutputSettings) {
            // structured like this so that Attributes can check we can write first, so it can add whitespace correctly
            accum.append(key)
            if (!shouldCollapseAttribute(key, value, out)) {
                accum.append("=\"")
                Entities.escape(
                    accum = accum,
                    data = value.orEmpty(),
                    out = out,
                    options = Entities.FOR_ATTRIBUTE
                )
                accum.append('"')
            }
        }

        private val xmlKeyReplace: Regex = Regex("[^-a-zA-Z0-9_:.]+")
        private val htmlKeyReplace: Regex = Regex("[\\x00-\\x1f\\x7f-\\x9f \"'/=]+")

        fun getValidKey(key: String, syntax: Syntax): String? = when (syntax) {
            Syntax.XML -> if (key.isXmlName()) key else xmlKeyReplace.replace(key, "_").takeIf { it.isXmlName() }
            Syntax.HTML -> if (isValidHtmlKey(key)) key else htmlKeyReplace.replace(key, "_").takeIf(::isValidHtmlKey)
        }

        private fun isValidHtmlKey(key: String): Boolean {
            // =~ [\x00-\x1f\x7f-\x9f "'/=]+
            val length = key.length
            if (length == 0) return false
            for (i in 0 until length) {
                val c = key[i]
                if ((c.code <= 0x1f) || (c.code in 0x7f..0x9f) || c == ' ' || c == '"' || c == '\'' || c == '/' || c == '=') return false
            }
            return true
        }

        // collapse unknown foo=null, known checked=null, checked="", checked=checked; write out others
        private fun shouldCollapseAttribute(key: String, value: String?, out: Document.OutputSettings): Boolean {
            return out.syntax === Syntax.HTML &&
                    (value == null || (value.isEmpty() || value.equals(key, ignoreCase = true)) && isBooleanAttribute(
                        key
                    ))
        }

        /**
         * Checks if this attribute name is defined as a boolean attribute in HTML5
         */
        fun isBooleanAttribute(key: String): Boolean {
            return booleanAttributes.binarySearch(key.lowercase()) >= 0
        }
    }
}
