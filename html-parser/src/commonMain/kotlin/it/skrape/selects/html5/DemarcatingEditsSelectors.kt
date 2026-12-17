package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<del>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.del(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("del$cssSelector", init)

/** Select `<ins>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.ins(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("ins$cssSelector", init)
