package it.skrape.selects

import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.select.Elements

/** Visible link [text] and the original href, including relative URLs. */
public data class Link(val text: String, val url: String)

/** Original img src and alt text. A missing alt is null, an explicit alt="" is empty. */
public data class Image(val altText: String?, val url: String)

// The traversal visits each matching node once even when selected subtrees overlap.
internal fun Elements.collectLinks(): List<Link> =
    this.select("[href]").mapNotNull { link -> link.attributeOrNull("href")?.let { Link(link.text(), it) } }

internal fun Elements.collectImages(): List<Image> =
    this.select("img[src]").mapNotNull { image ->
        image.attributeOrNull("src")?.let { Image(image.attributeOrNull("alt"), it) }
    }

/** All links in the selected subtrees, including the selected elements themselves. */
public val List<DocElement>.links: List<Link>
    get() = Elements(this.map { it.element }).collectLinks()

/** All images in the selected subtrees, including the selected elements themselves. */
public val List<DocElement>.images: List<Image>
    get() = Elements(this.map { it.element }).collectImages()
