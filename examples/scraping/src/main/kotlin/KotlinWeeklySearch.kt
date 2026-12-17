@file:Suppress("MagicNumber")

import it.skrape.core.htmlDocument
import it.skrape.fetcher.HttpFetcher
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import it.skrape.selects.Link
import it.skrape.selects.links
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.LocalDateTime

public suspend fun main() {
    KotlinWeekly().search("skrape.it").forEach { [text, url] ->
        println("$text — $url")
    }
}

public class KotlinWeekly(private val maxConcurrentRequests: Int = 4) {
    public suspend fun search(partialHref: String): List<Link> =
        fetchIssues(223..257, maxConcurrentRequests, ::scrape).filter { partialHref in it.url }.distinct()

    private suspend fun scrape(issueNumber: Int) =
        skrape(HttpFetcher) {
            request {
                url = "https://mailchi.mp/kotlinweekly/kotlin-weekly-$issueNumber"
            }.also { println("call ${it.preparedRequest.url} at ${LocalDateTime.now()}") }
            response {
                htmlDocument { findAll("a[href]").links }
            }
        }
}

internal suspend fun fetchIssues(
    issues: IntRange,
    maxConcurrentRequests: Int,
    scrape: suspend (Int) -> List<Link>,
): List<Link> = coroutineScope {
    val permits = Semaphore(maxConcurrentRequests)
    issues.map { issue ->
        async { permits.withPermit { scrape(issue) } }
    }.awaitAll().flatten()
}
