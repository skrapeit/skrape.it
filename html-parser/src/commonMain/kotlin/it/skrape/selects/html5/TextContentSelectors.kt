@file:Suppress("TooManyFunctions")

package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<blockquote>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.blockquote(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("blockquote$cssSelector", init)

/** Select `<dd>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.dd(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("dd$cssSelector", init)

/** Select `<dir>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.dir(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("dir$cssSelector", init)

/** Select `<dl>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.dl(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("dl$cssSelector", init)

/** Select `<dt>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.dt(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("dt$cssSelector", init)

/** Select `<figcaption>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.figcaption(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("figcaption$cssSelector", init)

/** Select `<figure>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.figure(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("figure$cssSelector", init)

/** Select `<hr>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.hr(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("hr$cssSelector", init)

/** Select `<li>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.li(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("li$cssSelector", init)

/** Select `<ol>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.ol(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("ol$cssSelector", init)

/** Select `<ul>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.ul(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("ul$cssSelector", init)

/** Select `<p>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.p(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("p$cssSelector", init)

/** Select `<pre>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.pre(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("pre$cssSelector", init)
