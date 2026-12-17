package it.skrape.internal.parser

import it.skrape.internal.parser.util.Normalizer.lowerCase
import it.skrape.internal.parser.util.Normalizer.normalize
import it.skrape.internal.parser.nodes.Attributes

/** Controls case preservation for tag and attribute names. */
internal class ParseSettings(
    private val preserveTagCase: Boolean,
    private val preserveAttributeCase: Boolean,
) {
    fun preserveTagCase(): Boolean = preserveTagCase

    fun preserveAttributeCase(): Boolean = preserveAttributeCase

    internal constructor(copy: ParseSettings?) : this(
        copy!!.preserveTagCase,
        copy.preserveAttributeCase,
    )

    /**
     * Normalizes a tag name according to the case preservation setting.
     */
    fun normalizeTag(name: String): String {
        var trimmedName = name.trim { it <= ' ' }
        if (!preserveTagCase) trimmedName = lowerCase(trimmedName)
        return trimmedName
    }

    /**
     * Normalizes an attribute according to the case preservation setting.
     */
    fun normalizeAttribute(name: String): String {
        var trimmedName = name.trim { it <= ' ' }
        if (!preserveAttributeCase) trimmedName = lowerCase(trimmedName)
        return trimmedName
    }

    fun normalizeAttributes(attributes: Attributes?) {
        if (!preserveAttributeCase) {
            attributes?.normalize()
        }
    }

    companion object {
        /**
         * HTML default settings: both tag and attribute names are lower-cased during parsing.
         */
        val htmlDefault: ParseSettings = ParseSettings(preserveTagCase = false, preserveAttributeCase = false)

        /**
         * Preserve both tag and attribute case.
         */
        val preserveCase: ParseSettings = ParseSettings(preserveTagCase = true, preserveAttributeCase = true)

        /** Returns the normal name that a Tag will have (trimmed and lower-cased)  */
        fun normalName(name: String?): String {
            return normalize(name!!.trim { it <= ' ' })
        }
    }
}

internal fun String.asciiLowercase(): String {
    if (none { it in 'A'..'Z' }) return this
    return buildString(length) {
        for (c in this@asciiLowercase) append(if (c in 'A'..'Z') c.lowercaseChar() else c)
    }
}
