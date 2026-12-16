package it.skrape.consumer

import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.Fetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.extract
import it.skrape.fetcher.skrape

fun parseTitle(html: String): String = htmlDocument(html) { titleText }

suspend fun fetchTitle(pageUrl: String): String = skrape {
    request {
        url = pageUrl
        headers { "Accept" to "text/html" }
    }
    extract { titleText }
}

data class Article(val title: String, val author: String?)

internal val readArticle = extractor {
    Article("h1" { text }, ".author" { textOrNull })
}

suspend fun fetchArticle(
    pageUrl: String,
    fetcher: Fetcher<Request> = HttpFetcher,
): Article = skrape(fetcher) {
    request { url = pageUrl }
    extract(readArticle)
}
