package it.skrape.fetcher

public class Scraper<R>(public val fetcher: NonBlockingFetcher<R>, public val preparedRequest: R) {
    public constructor(client: NonBlockingFetcher<R>) : this(client, client.requestBuilder)

    public suspend fun request(init: suspend R.() -> Unit): Scraper<R> {
        init(preparedRequest)
        return this
    }

    public suspend fun scrape(): Result = fetcher.fetch(preparedRequest)
}

public suspend fun <R, T> skrape(fetcher: NonBlockingFetcher<R>, init: suspend Scraper<R>.() -> T): T =
    Scraper(fetcher).init()

public suspend fun <T> Scraper<*>.response(result: suspend Result.() -> T): T = scrape().result()

/** Fetch the response, create a value, then populate it using that response. */
public suspend fun <T : Any> Scraper<*>.extractIt(
    factory: () -> T,
    result: Result.(T) -> Unit,
): T = response { factory().also { result(it) } }
