package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<details>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.details(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("details$cssSelector", init)

/** Select `<dialog>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.dialog(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("dialog$cssSelector", init)

/** Select `<menu>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.menu(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("menu$cssSelector", init)

/** Select `<menuitem>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.menuitem(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("menuitem$cssSelector", init)

/** Select `<summary>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.summary(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("summary$cssSelector", init)
