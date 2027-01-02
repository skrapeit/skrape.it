# Build a job aggregator in Kotlin

Use one rule per layout, map the results to the same fields and remove duplicates by a stable identifier.

**Example.** Two career pages list open positions. One puts each role in a card and the other
uses a list. A role syndicated on both pages should appear once, with a working link.

## Map two layouts to one type

Use these saved listings in `Main.kt` of the [JVM quickstart](../README.md) and run
`gradle run`. Each page has its own selector and base URL.

```kotlin
import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.selects.html5.a

data class Job(val title: String, val url: String, val location: String?)

val job = extractor {
    Job(
        title = a { text },
        url = a { absoluteUrl("href") }.also { require(it.isNotBlank()) },
        location = ".location" { textOrNull },
    )
}

val cards = extractor { "article.vacancy" { each(job) } }
val listings = extractor { "#openings li" { each(job) } }

fun main() {
    val employer = htmlDocument("""
        <article class="vacancy">
          <a href="/roles/42">Kotlin Engineer</a>
          <span class="location">Remote</span>
        </article>
    """, "https://team.example/")
    val board = htmlDocument("""
        <ul id="openings">
          <li><a href="https://team.example/roles/42">Kotlin Engineer</a></li>
          <li><a href="/roles/7">Product Designer</a></li>
        </ul>
    """, "https://board.example/")

    val jobs = (employer.extract(cards) + board.extract(listings)).distinctBy { it.url }
    check(jobs.first().location == "Remote")
    check(jobs.last() == Job("Product Designer", "https://board.example/roles/7", null))
    check(jobs.size == 2)
    jobs.forEach(::println)
}
```

## Keep the employer’s version

`absoluteUrl` resolves relative links before comparison. `distinctBy` keeps the first
entry for each URL, so the employer’s location survives. Two different URLs for the
same role still count as two jobs. Use a common posting ID if both sources provide one.

For real pages, replace the two calls to `extract` with `skrape(employerUrl, cards)` and
`skrape(boardUrl, listings)` in a suspending function. Import `it.skrape.fetcher.skrape`.
If a page changes, [test each layout separately](webtests.md) before merging the results.

[Explore nested extractors](../extractors.md) · [Turn the result into JSON](../extractors.md#turn-the-result-into-json)
