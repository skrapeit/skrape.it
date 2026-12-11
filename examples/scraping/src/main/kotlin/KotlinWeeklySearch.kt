@file:Suppress("MagicNumber")

import it.skrape.core.htmlDocument
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import it.skrape.selects.eachHref
import it.skrape.selects.html5.a
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.LocalDateTime

public suspend fun main() {
    KotlinWeekly().search("skrape.it").forEach {
        println(it)
    }
}

public class KotlinWeekly {

    public suspend fun search(partialHref: String): List<String> = coroutineScope {
        (223..257).map { issueNumber ->
            async { scrape(issueNumber) }
        }.awaitAll().flatten().filter { it.contains(partialHref) }
    }

    private suspend fun scrape(issueNumber: Int) =
        skrape(AsyncFetcher) {
            request {
                url = "https://mailchi.mp/kotlinweekly/kotlin-weekly-$issueNumber"
            }.also { println("call ${it.preparedRequest.url} at ${LocalDateTime.now()}") }
            response {
                htmlDocument {
                    a {
                        findAll {
                            eachHref
                        }
                    }
                }
            }
        }
}
