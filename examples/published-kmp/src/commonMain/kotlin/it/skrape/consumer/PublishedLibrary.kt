package it.skrape.consumer

import it.skrape.core.htmlDocument
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.NonBlockingFetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape

fun parseTitle(html: String): String = htmlDocument(html) { titleText }

suspend fun fetchTitle(pageUrl: String): String = skrape {
    request {
        url = pageUrl
        headers { "Accept" to "text/html" }
    }
    response { htmlDocument { titleText } }
}

data class Article(val title: String, val author: String?)

suspend fun fetchArticle(
    pageUrl: String,
    fetcher: NonBlockingFetcher<Request> = AsyncFetcher,
): Article = skrape(fetcher) {
    request { url = pageUrl }
    response {
        htmlDocument {
            Article(
                title = findFirst("h1").text,
                author = findFirstOrNull(".author") { text },
            )
        }
    }
}
