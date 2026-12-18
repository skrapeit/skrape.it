package it.skrape.internal.parser

/** Tokenization folds HTML names but XML retains their original spelling. */
internal class ParseSettings private constructor(
    val preserveTagCase: Boolean,
    val preserveAttributeCase: Boolean,
) {
    fun normalizeTag(name: String): String = name.trimName(preserveTagCase)
    fun normalizeAttribute(name: String): String = name.trimName(preserveAttributeCase)

    private fun String.trimName(preserveCase: Boolean): String =
        if (preserveCase) trim { it <= ' ' } else normalName(this)

    companion object {
        val htmlDefault = ParseSettings(preserveTagCase = false, preserveAttributeCase = false)
        val preserveCase = ParseSettings(preserveTagCase = true, preserveAttributeCase = true)

        fun normalName(name: String): String = name.trim { it <= ' ' }.lowercase()
    }
}

internal fun String.asciiLowercase(): String {
    if (none { it in 'A'..'Z' }) return this
    return buildString(length) {
        for (c in this@asciiLowercase) append(if (c in 'A'..'Z') c.lowercaseChar() else c)
    }
}
