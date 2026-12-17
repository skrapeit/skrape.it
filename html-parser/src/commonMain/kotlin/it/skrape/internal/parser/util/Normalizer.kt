package it.skrape.internal.parser.util

import it.skrape.internal.parser.nodes.Attribute
import it.skrape.internal.parser.nodes.Document

/**
 * Util methods for normalizing strings.
 */
internal object Normalizer {
    /** Drops the input string to lower case.  */
    fun lowerCase(input: String?): String {
        return input?.lowercase() ?: ""
    }

    /** Lower-cases and trims the input string.  */
    fun normalize(input: String?): String {
        return lowerCase(input).trim { it <= ' ' }
    }

    /** If a string literal, just lower case the string; otherwise lower-case and trim.  */
    fun normalize(input: String?, isStringLiteral: Boolean): String {
        return if (isStringLiteral) lowerCase(input) else normalize(input)
    }

    /** Minimal helper to get an otherwise OK HTML name like "foo<bar" to "foo_bar". */
    fun xmlSafeTagName(tagname: String): String? {
        return Attribute.getValidKey(tagname, Document.OutputSettings.Syntax.XML) // Reuses the Attribute key normal, which is same for xml tag names
    }
}
