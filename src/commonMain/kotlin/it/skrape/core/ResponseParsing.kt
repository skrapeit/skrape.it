package it.skrape.core

import it.skrape.fetcher.SkrapeResponse
import it.skrape.selects.Doc

/**
 * Parses the body as HTML on each access, resolving relative URLs against the final response URL.
 * Read several fields from a local document or a single [htmlDocument] block to parse only once.
 */
public val SkrapeResponse.document: Doc
    get() = htmlDocument(body, baseUri)

/** Extracts a value from the response's HTML document. */
public fun <T> SkrapeResponse.htmlDocument(init: Doc.() -> T): T = document.init()
