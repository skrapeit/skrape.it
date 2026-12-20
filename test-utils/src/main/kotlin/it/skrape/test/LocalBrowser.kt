package it.skrape.test

import it.skrape.browser.BrowserBackend
import it.skrape.fetcher.Request

/** Adapt inline rendering without adding a method to every BrowserBackend. */
public class LocalBrowser(
    backend: BrowserBackend,
    public val renderHtml: suspend (String) -> String,
) : BrowserBackend by backend

public class LocalBrowserFactory(private val create: (Request.() -> Unit) -> LocalBrowser) {
    public operator fun invoke(configure: Request.() -> Unit = {}): LocalBrowser = create(configure)
}
