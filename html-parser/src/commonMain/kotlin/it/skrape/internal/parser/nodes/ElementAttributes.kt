package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.util.URLUtil

private const val BASE_URI = "/baseUri"
internal fun Element.inheritedBaseUri(): String {
    var current: Element? = this
    while (current != null) {
        val values = current.attributes
        if (values != null && values.hasKey(BASE_URI)) return values[BASE_URI]
        current = current.parentRef
    }
    return ""
}

internal fun Element.setBaseUri(uri: String) = attributes().put(BASE_URI, uri)
internal val Element.preservesAttributeCase: Boolean
    get() = ownerDocument()?.parser()?.settings()?.preserveAttributeCase == true
internal fun Element.attributes(): Attributes = attributes ?: Attributes().also { attributes = it }

/** XML and HTML share exact matches, but only HTML folds case on a miss. */
internal fun Element.attributeOrNull(key: String): String? {
    val values = attributes ?: return null
    return values.value(key) ?: values.value(key, ignoreCase = true)?.takeUnless { preservesAttributeCase }
}

internal fun Element.absUrl(attributeKey: String): String {
    require(attributeKey.isNotEmpty()) { "Empty attribute key" }
    return attributeOrNull(attributeKey)?.let { URLUtil.resolve(baseUri, it) }.orEmpty()
}

internal fun Element.attr(key: String): String =
    attributeOrNull(key) ?: if (key.startsWith("abs:")) absUrl(key.removePrefix("abs:")) else ""

internal fun Element.hasAttr(key: String): Boolean =
    attributeOrNull(key) != null || key.startsWith("abs:") && absUrl(key.removePrefix("abs:")).isNotEmpty()

internal fun Element.attr(key: String, value: String?): Element = apply {
    val settings = ownerDocument()?.parser()?.settings() ?: ParseSettings.htmlDefault
    attributes().put(settings.normalizeAttribute(key), value, ignoreCase = !settings.preserveAttributeCase)
}
