package it.skrape.browser.moli

import it.skrape.browser.BrowserStep

internal fun List<BrowserStep>.usesFetch(): Boolean = when (size) {
    0 -> true
    1 -> first() is BrowserStep.WaitFor || first() is BrowserStep.JavaScript
    2 -> first() is BrowserStep.WaitFor && last() is BrowserStep.JavaScript
    else -> false
}
