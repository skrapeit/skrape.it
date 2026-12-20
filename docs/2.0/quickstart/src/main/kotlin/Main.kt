import it.skrape.core.extract
import it.skrape.core.extractor
import it.skrape.core.htmlDocument
import it.skrape.fetcher.skrape
import it.skrape.selects.html5.a

data class Story(val title: String, val url: String, val site: String?)

val story = extractor {
    Story(
        title = a { text },
        url = a { absoluteUrl("href") },
        site = ".sitestr" { textOrNull },
    )
}

val frontPage = extractor { ".titleline" { each(story) } }

const val hackerNews = "https://news.ycombinator.com/"

suspend fun main(args: Array<String>) {
    val stories = when (val source = args.firstOrNull()) {
        "sample" -> htmlDocument(sample, hackerNews).extract(frontPage)
        else -> skrape(source ?: hackerNews, frontPage)
    }
    check(stories.isNotEmpty()) { "No headlines found. Check the page and the .titleline selector." }
    stories.take(5).forEach { println("${it.title} (${it.site ?: "HN"})\n${it.url}") }
}

val sample = """
    <span class="titleline">
      <a href="https://kotlinlang.org/">Kotlin</a>
      <span class="sitebit">(<a href="from?site=kotlinlang.org"><span class="sitestr">kotlinlang.org</span></a>)</span>
    </span>
    <span class="titleline">
      <a href="item?id=42">Ask HN: What are you building?</a>
    </span>
""".trimIndent()
