package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<html>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.html(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("html$cssSelector", init)
