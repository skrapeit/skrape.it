@file:MustUseReturnValues

package it.skrape.core

import it.skrape.internal.dom.classTokens
import it.skrape.internal.parser.util.StringUtil
import it.skrape.selects.DocElement

/**
 * Read the first HTML head's direct children, in order, without fetching linked resources.
 * Apply with `document.extract(pageMetadata)`, `skrape(url, pageMetadata)` or `extract(pageMetadata)`.
 * Blank values are skipped. A template's contents and declarations in the body are ignored.
 */
public val pageMetadata: Extractor<PageMetadata> = extractor {
    val head = if (this is DocElement && tagName == "head") this else findFirstOrNull("head")
    PageMetadata(buildList {
        head?.children?.forEachIndexed { index, node ->
            when (node.tagName) {
                "title" -> {
                    val title = StringUtil.normaliseWhitespace(node.text).trim()
                    if (title.isNotEmpty()) add(MetadataEntry("title", title, index))
                }
                "meta" -> node.metaEntry(index)?.let(::add)
                "link" -> addLinks(node, index)
            }
        }
    })
}

/**
 * Snapshot of supported head declarations. [entries] preserves duplicates and document order.
 * Text shortcuts return the first nonblank declaration of that kind, or null. Open Graph and
 * social card values remain separate so callers can choose their own fallback order.
 */
public class PageMetadata internal constructor(public val entries: List<MetadataEntry>) {
    public val title: String? = entries.firstOrNull { it.key == "title" }?.value
    public val description: String? = entries.firstOrNull { it.key == "description" }?.value
    public val author: String? = entries.firstOrNull { it.key == "author" }?.value

    /** First resolvable canonical link. Inspect `metadata["canonical"]` for conflicting declarations. */
    public val canonicalUrl: String? = entries.firstNotNullOfOrNull { if (it.key == "canonical") it.url else null }

    /** Icon, Apple touch icon and mask icon links, including unresolved ones. */
    public val icons: List<MetadataEntry> get() = entries.filter { it.key in iconRelations }

    /** Alternate links with a nonblank hreflang, including x-default. */
    public val alternateLanguages: List<MetadataEntry> get() = this["alternate"]

    /** All declarations for a case-insensitive key such as `og:image` or `twitter:card`. */
    public operator fun get(key: String): List<MetadataEntry> = entries.filter { it.key.equals(key, ignoreCase = true) }
}

/**
 * A single declaration. [key] is the lowercased field or link relation.
 * [value] preserves the decoded attribute without ASCII padding, or normalized title text.
 * [headIndex] is the zero-based element position among all head children.
 * [keyAttribute] identifies name, property or rel and is null for a title element.
 * [url] is resolved with [DocElement.absoluteUrl] for known URL fields and is null for text
 * or unresolved references. [language] preserves the trimmed hreflang of an alternate.
 */
public class MetadataEntry internal constructor(
    public val key: String,
    public val value: String,
    public val headIndex: Int,
    public val keyAttribute: String? = null,
    public val url: String? = null,
    public val language: String? = null,
)

private val textFields = setOf("description", "author")
private val iconRelations = setOf("icon", "apple-touch-icon", "apple-touch-icon-precomposed", "mask-icon")
private val socialUrls = setOf(
    "og:url", "og:image", "og:image:url", "og:image:secure_url",
    "og:video", "og:video:url", "og:video:secure_url",
    "og:audio", "og:audio:url", "og:audio:secure_url",
    "twitter:url", "twitter:image", "twitter:image:src", "twitter:player", "twitter:player:stream",
)

// Keep non-ASCII spaces in references, matching the document URL resolver.
private fun DocElement.nonBlank(name: String): String? =
    attribute(name)?.trim { it <= ' ' }?.takeUnless { it.isBlank() }

private fun DocElement.metaEntry(index: Int): MetadataEntry? {
    val value = nonBlank("content") ?: return null
    return field("property", value, index) ?: field("name", value, index)
}

private fun DocElement.field(attribute: String, value: String, index: Int): MetadataEntry? {
    val key = nonBlank(attribute)?.lowercase()?.takeIf {
        it in textFields || it.startsWith("og:") || it.startsWith("twitter:")
    } ?: return null
    val isUrl = key in socialUrls || key.startsWith("twitter:app:url:")
    val url = if (isUrl) absoluteUrl("content").ifEmpty { null } else null
    return MetadataEntry(key, value, index, attribute, url)
}

private fun MutableList<MetadataEntry>.addLinks(node: DocElement, index: Int) {
    val href = node.nonBlank("href") ?: return
    val relations = node.nonBlank("rel") ?: return
    val url = node.absoluteUrl("href").ifEmpty { null }
    for (key in classTokens(relations.lowercase())) {
        val language = if (key == "alternate") node.nonBlank("hreflang") else null
        if (key == "canonical" || key in iconRelations || language != null) {
            add(MetadataEntry(key, href, index, "rel", url, language))
        }
    }
}
