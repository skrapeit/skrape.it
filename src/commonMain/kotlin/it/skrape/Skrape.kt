package it.skrape

import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.Request
import it.skrape.fetcher.Scraper
import it.skrape.fetcher.skrape

/** Scrape a URL with the default HTTP client for the current platform. */
public suspend fun <T> skrape(init: suspend Scraper<Request>.() -> T): T = skrape(AsyncFetcher, init)
