package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

fun parseTitle(html: String): String = htmlDocument(html) { titleText }

suspend fun fetchTitle(pageUrl: String): String = skrape(AsyncFetcher) {
    request { url = pageUrl }
    response { htmlDocument { titleText } }
}
