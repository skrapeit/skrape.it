package it.skrape.internal.dom

/** One parse per call. The base URI belongs to this document, never to the parser. */
internal fun interface DocumentParser {
    fun parse(source: String, baseUri: String, format: DocumentFormat): DomDocument
}

internal enum class DocumentFormat { HTML, HTML_WITH_XML_CHARACTERS, XML }

internal interface DomDocument : DomElement {
    val titleText: String
}

/**
 * Read-only view for the scraping DSL. Implementations preserve node identity across
 * queries and navigation so overlapping selections can distinguish equal-looking nodes.
 */
internal interface DomElement {
    val tagName: String
    /** The tag spelling used by CSS type selectors. */
    val normalizedTagName: String get() = tagName.lowercase()
    val text: String
    val ownText: String
    val wholeText: String
    val textContent: String
    val html: String
    val outerHtml: String
    val cssSelector: String
    val attributeMap: Map<String, String>
    val children: List<DomElement>
    val parents: List<DomElement>
    val siblings: List<DomElement>

    fun forEachChildNode(onText: (String) -> Unit, onElement: (DomElement) -> Unit)

    /** The receiver followed by its descendants in document order. */
    val subtree: Sequence<DomElement>

    /** Excludes the receiver. Validate eagerly and throw [SelectorParseException] for invalid CSS. */
    fun descendants(css: String): Sequence<DomElement>

    /** A missing attribute is null. A present empty attribute is the empty string. */
    fun attribute(key: String): String?
    fun absoluteUrl(key: String): String
    fun matchesHtml(expected: String): Boolean
    fun matchesInnerHtml(expected: String): Boolean
}

internal class SelectorParseException(message: String?, cause: Throwable? = null) :
    IllegalStateException(message, cause)
