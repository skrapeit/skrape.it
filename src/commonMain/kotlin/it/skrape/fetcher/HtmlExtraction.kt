package it.skrape.fetcher

import it.skrape.core.htmlDocument
import it.skrape.selects.Doc

/**
 * Read the current response as HTML, using the final response URL as the base for links.
 * Shares the request with [response]. Return the value of [read] directly, including null.
 */
public suspend fun <T> Scraper<*>.extract(read: Doc.() -> T): T =
    response { htmlDocument(read) }

/** Fetch [pageUrl] with the default HTTP client and read its HTML in one step. */
public suspend fun <T> skrape(pageUrl: String, read: Doc.() -> T): T = skrape {
    request { url = pageUrl }
    extract(read)
}
