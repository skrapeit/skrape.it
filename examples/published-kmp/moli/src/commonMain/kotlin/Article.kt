package it.skrape.consumer.moli

import it.skrape.browser.extract
import it.skrape.browser.moli.moliBrowser
import it.skrape.browser.skrape

suspend fun articleTitle(articleUrl: String): String = skrape(moliBrowser()) {
    request {
        url = articleUrl
        actions {
            waitFor("h1")
            javascript("await Promise.resolve(); document.querySelector('h1').textContent += ' ✓'")
        }
    }
    extract { "h1" { text } }
}
