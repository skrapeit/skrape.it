package it.skrape.fetcher

import kotlinx.coroutines.runBlocking

/** Blocks the calling thread until the scrape completes and returns its result. */
public fun <R, T> skrapeBlocking(
    fetcher: NonBlockingFetcher<R>,
    init: suspend Scraper<R>.() -> T,
): T = runBlocking { skrape(fetcher, init) }
