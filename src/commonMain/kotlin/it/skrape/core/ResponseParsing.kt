package it.skrape.core

import it.skrape.fetcher.Result
import it.skrape.selects.Doc

/** Parses the response as HTML, resolving relative URLs against the final response URL. */
public val Result.document: Doc
    get() = htmlDocument(responseBody, baseUri)

/** Extracts a value from the response's HTML document. */
public fun <T> Result.htmlDocument(init: Doc.() -> T): T = document.init()
