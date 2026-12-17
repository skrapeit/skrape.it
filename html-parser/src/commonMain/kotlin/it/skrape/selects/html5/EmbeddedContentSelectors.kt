package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<applet>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.applet(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("applet$cssSelector", init)

/** Select `<embed>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.embed(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("embed$cssSelector", init)

/** Select `<iframe>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.iframe(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("iframe$cssSelector", init)

/** Select `<noembed>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.noembed(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("noembed$cssSelector", init)

/** Select `<object>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
@Suppress("FunctionNaming")
public fun <T> CssSelectable.`object`(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("object$cssSelector", init)

/** Select `<param>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.param(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("param$cssSelector", init)

/** Select `<picture>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.picture(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("picture$cssSelector", init)

/** Select `<source>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.source(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("source$cssSelector", init)
