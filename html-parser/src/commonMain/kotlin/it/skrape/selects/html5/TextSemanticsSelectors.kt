@file:Suppress("TooManyFunctions")

package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<a>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.a(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("a$cssSelector", init)

/** Select `<abbr>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.abbr(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("abbr$cssSelector", init)

/** Select `<b>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.b(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("b$cssSelector", init)

/** Select `<bdi>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.bdi(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("bdi$cssSelector", init)

/** Select `<bdo>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.bdo(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("bdo$cssSelector", init)

/** Select `<br>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.br(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("br$cssSelector", init)

/** Select `<cite>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.cite(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("cite$cssSelector", init)

/** Select `<code>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.code(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("code$cssSelector", init)

/** Select `<data>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.data(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("data$cssSelector", init)

/** Select `<dfn>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.dfn(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("dfn$cssSelector", init)

/** Select `<em>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.em(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("em$cssSelector", init)

/** Select `<i>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.i(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("i$cssSelector", init)

/** Select `<kbd>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.kbd(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("kbd$cssSelector", init)

/** Select `<mark>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.mark(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("mark$cssSelector", init)

/** Select `<q>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.q(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("q$cssSelector", init)

/** Select `<rb>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.rb(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("rb$cssSelector", init)

/** Select `<rtc>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.rtc(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("rtc$cssSelector", init)

/** Select `<ruby>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.ruby(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("ruby$cssSelector", init)

/** Select `<s>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.s(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("s$cssSelector", init)

/** Select `<samp>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.samp(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("samp$cssSelector", init)

/** Select `<small>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.small(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("small$cssSelector", init)

/** Select `<span>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.span(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("span$cssSelector", init)

/** Select `<strong>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.strong(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("strong$cssSelector", init)

/** Select `<sub>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.sub(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("sub$cssSelector", init)

/** Select `<sup>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.sup(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("sup$cssSelector", init)

/** Select `<time>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.time(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("time$cssSelector", init)

/** Select `<tt>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.tt(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("tt$cssSelector", init)

/** Select `<u>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.u(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("u$cssSelector", init)

/** Select `<var>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
@Suppress("FunctionNaming")
public fun <T> CssSelectable.`var`(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("var$cssSelector", init)

/** Select `<wbr>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.wbr(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("wbr$cssSelector", init)
