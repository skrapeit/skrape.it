package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<caption>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.caption(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("caption$cssSelector", init)

/** Select `<col>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.col(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("col$cssSelector", init)

/** Select `<colgroup>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.colgroup(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("colgroup$cssSelector", init)

/** Select `<table>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.table(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("table$cssSelector", init)

/** Select `<tbody>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.tbody(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("tbody$cssSelector", init)

/** Select `<td>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.td(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("td$cssSelector", init)

/** Select `<tfoot>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.tfoot(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("tfoot$cssSelector", init)

/** Select `<th>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.th(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("th$cssSelector", init)

/** Select `<thead>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.thead(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("thead$cssSelector", init)

/** Select `<tr>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.tr(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("tr$cssSelector", init)
