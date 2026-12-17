package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.helper.Validate
import it.skrape.internal.parser.util.QuietAppendable

import it.skrape.internal.parser.nodes.Document.OutputSettings.Syntax
import it.skrape.internal.parser.text.binarySearchBy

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

    val key: String = key.also { Validate.notEmpty(it) }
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

        protected fun html(key: String, value: String?, accum: QuietAppendable, out: Document.OutputSettings) {
            val resultKey: String = getValidKey(key, out.syntax()) ?: return // can't write it :(
            htmlNoValidate(resultKey, value, accum, out)
        }

        fun htmlNoValidate(key: String, value: String?, accum: QuietAppendable, out: Document.OutputSettings) {
            // structured like this so that Attributes can check we can write first, so it can add whitespace correctly
            accum.append(key)
            if (!shouldCollapseAttribute(key, value, out)) {
                accum.append("=\"")
                Entities.escape(
                    accum = accum,
                    data = value.orEmpty(),
                    out = out,
                    options = Entities.ForAttribute
                )
                accum.append('"')
            }
        }

        private val xmlKeyReplace: Regex = Regex("[^-a-zA-Z0-9_:.]+")
        private val htmlKeyReplace: Regex = Regex("[\\x00-\\x1f\\x7f-\\x9f \"'/=]+")

        /**
         * Get a valid attribute key for the given syntax. If the key is not valid, it will be coerced into a valid key.
         * @param key the original attribute key
         * @param syntax HTML or XML
         * @return the original key if it's valid; a key with invalid characters replaced with "_" otherwise; or null if a valid key could not be created.
         */

        fun getValidKey(key: String, syntax: Syntax): String? {
            return when (syntax) {
                Syntax.xml -> {
                    if (!isValidXmlKey(key)) {
                        val newKey = xmlKeyReplace.replace(key, "_")
                        if (isValidXmlKey(newKey)) newKey else null
                    } else {
                        key
                    }
                }

                Syntax.html -> {
                    if (!isValidHtmlKey(key)) {
                        val newKey = htmlKeyReplace.replace(key, "_")
                        if (isValidHtmlKey(newKey)) newKey else null
                    } else {
                        key
                    }
                }
            }
        }

        // perf critical in html() so using manual scan vs regex:
        // note that we aren't using anything in supplemental space, so OK to iter charAt
        private fun isValidXmlKey(key: String): Boolean {
            // =~ [a-zA-Z_:][-a-zA-Z0-9_:.]*
            val length = key.length
            if (length == 0) return false
            var c = key[0]
            if (!((c in 'a'..'z') || (c in 'A'..'Z') || (c == '_') || (c == ':'))) return false
            for (i in 1 until length) {
                c = key[i]
                if (!((c in 'a'..'z') || (c in 'A'..'Z') || (c in '0'..'9') || c == '-' || c == '_' || c == ':' || c == '.')) return false
            }
            return true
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
        protected fun shouldCollapseAttribute(key: String, value: String?, out: Document.OutputSettings): Boolean {
            return out.syntax() === Syntax.html &&
                    (value == null || (value.isEmpty() || value.equals(key, ignoreCase = true)) && isBooleanAttribute(
                        key
                    ))
        }

        /**
         * Checks if this attribute name is defined as a boolean attribute in HTML5
         */
        fun isBooleanAttribute(key: String): Boolean {
            return booleanAttributes.binarySearchBy { it.compareTo(key.lowercase()) } >= 0
        }
    }
}
