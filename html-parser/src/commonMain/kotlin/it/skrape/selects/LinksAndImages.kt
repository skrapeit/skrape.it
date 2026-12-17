package it.skrape.selects

import it.skrape.internal.dom.DomElement

/** Visible link [text] and the original href, including relative URLs. */
public data class Link(val text: String, val url: String)

/** Original img src and alt text. A missing alt is null, an explicit alt="" is empty. */
public data class Image(val altText: String?, val url: String)

internal fun Sequence<DomElement>.collectLinks(): List<Link> =
    collectByAttribute("href") { Link(text, it) }

internal fun Sequence<DomElement>.collectImages(): List<Image> =
    filter { it.tagName.equals("img", ignoreCase = true) }
        .collectByAttribute("src") { Image(attribute("alt"), it) }

// Deduplicate only matching nodes, keeping distinct nodes with equal text and URLs.
private inline fun <T> Sequence<DomElement>.collectByAttribute(
    key: String,
    read: DomElement.(String) -> T,
): List<T> = buildList {
    val seen = hashSetOf<DomElement>()
    for (node in this@collectByAttribute) {
        val value = node.attribute(key) ?: continue
        if (seen.add(node)) add(node.read(value))
    }
}

/** All links in the selected subtrees, including the selected elements themselves. */
public val List<DocElement>.links: List<Link>
    get() = asSequence().flatMap { it.element.subtree }.collectLinks()

/** All images in the selected subtrees, including the selected elements themselves. */
public val List<DocElement>.images: List<Image>
    get() = asSequence().flatMap { it.element.subtree }.collectImages()
