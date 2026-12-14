import it.skrape.core.htmlDocument
import it.skrape.fetcher.response
import it.skrape.fetcher.skrape
import it.skrape.matchers.toBe

suspend fun main(args: Array<String>) {
    val page = htmlDocument("""<h1>News</h1><a href="/news">Read</a>""")
    val title = page.findFirst("h1").text
    val author = page.findFirstOrNull(".author")?.text ?: "Anonymous"
    title toBe "News"
    println("$title by $author")
    println(page.eachLink.single().url)

    if (args.isNotEmpty()) {
        val remoteTitle = skrape {
            request { url = args.first() }
            response { htmlDocument { titleText } }
        }
        println(remoteTitle)
    }
}
