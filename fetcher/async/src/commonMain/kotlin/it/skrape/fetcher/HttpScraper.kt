package it.skrape.fetcher

/** Fetches HTML using skrape.it's shared Ktor HTTP client. */
public suspend fun <T> skrape(init: suspend Scraper<Request>.() -> T): T = skrape(AsyncFetcher, init)
