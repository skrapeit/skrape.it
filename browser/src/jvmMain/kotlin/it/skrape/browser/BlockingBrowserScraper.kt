package it.skrape.browser

import kotlinx.coroutines.runBlocking

/** Blocks the calling thread until the browser scrape completes and returns its result. */
public fun <T> skrapeBlocking(browser: BrowserBackend, init: suspend BrowserScraper.() -> T): T =
    runBlocking { skrape(browser, init) }
