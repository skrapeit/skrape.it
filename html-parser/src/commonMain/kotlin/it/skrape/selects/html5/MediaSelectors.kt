package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<area>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.area(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("area$cssSelector", init)

/** Select `<audio>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.audio(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("audio$cssSelector", init)

/** Select `<img>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.img(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("img$cssSelector", init)

/** Select `<map>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.map(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("map$cssSelector", init)

/** Select `<track>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.track(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("track$cssSelector", init)

/** Select `<video>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.video(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("video$cssSelector", init)
