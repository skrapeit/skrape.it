package it.skrape.internal.parser.text

internal expect val isJavaScript: Boolean

// JavaScript requires the case-insensitive flag outside the pattern.
internal fun jsSupportedRegex(regex: String): Regex {
    return if (isJavaScript && regex.contains("(?i)")) {
        Regex(regex.replace("(?i)", ""), RegexOption.IGNORE_CASE)
    } else {
        Regex(regex)
    }
}
