package it.skrape.browser.moli

import it.skrape.browser.BrowserBackend

public actual fun moliBrowser(): BrowserBackend = MoliBackend()
