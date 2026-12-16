package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<base>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.base(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("base$cssSelector", init)

/** Select `<head>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.head(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("head$cssSelector", init)

/** Select `<link>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.link(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("link$cssSelector", init)

/** Select `<meta>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.meta(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("meta$cssSelector", init)

/** Select `<style>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.style(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("style$cssSelector", init)

/** Select `<title>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.title(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("title$cssSelector", init)
