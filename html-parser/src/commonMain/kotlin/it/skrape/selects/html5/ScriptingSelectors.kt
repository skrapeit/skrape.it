package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<script>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.script(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("script$cssSelector", init)

/** Select `<canvas>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.canvas(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("canvas$cssSelector", init)

/** Select `<noscript>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.noscript(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("noscript$cssSelector", init)
