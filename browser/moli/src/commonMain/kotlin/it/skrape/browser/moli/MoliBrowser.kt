package it.skrape.browser.moli

import it.skrape.browser.BrowserBackend

/**
 * Creates a local browser with an isolated page per render.
 *
 * The JVM provisions the desktop executable on first use. Android and iOS embed Moli
 * and use DOM activation for clicks, so click events can be untrusted. Embedded
 * sessions reject request headers and proxies before opening a page.
 */
public expect fun moliBrowser(): BrowserBackend
