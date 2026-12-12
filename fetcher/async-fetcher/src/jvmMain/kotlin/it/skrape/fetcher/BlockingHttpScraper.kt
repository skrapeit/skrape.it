package it.skrape.fetcher

/** Runs the Ktor HTTP scraper and blocks the calling thread until it returns. */
public fun <T> skrapeBlocking(init: suspend Scraper<Request>.() -> T): T = skrapeBlocking(AsyncFetcher, init)
