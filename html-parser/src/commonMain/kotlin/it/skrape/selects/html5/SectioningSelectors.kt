@file:Suppress("TooManyFunctions")

package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<body>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.body(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("body$cssSelector", init)

/** Select `<div>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.div(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("div$cssSelector", init)

/** Select `<section>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.section(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("section$cssSelector", init)

/** Select `<nav>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.nav(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("nav$cssSelector", init)

/** Select `<article>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.article(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("article$cssSelector", init)

/** Select `<aside>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.aside(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("aside$cssSelector", init)

/** Select `<h1>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.h1(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("h1$cssSelector", init)

/** Select `<h2>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.h2(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("h2$cssSelector", init)

/** Select `<h3>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.h3(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("h3$cssSelector", init)

/** Select `<h4>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.h4(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("h4$cssSelector", init)

/** Select `<h5>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.h5(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("h5$cssSelector", init)

/** Select `<h6>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.h6(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("h6$cssSelector", init)

/** Select `<header>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.header(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("header$cssSelector", init)

/** Select `<footer>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.footer(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("footer$cssSelector", init)

/** Select `<address>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.address(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("address$cssSelector", init)

/** Select `<main>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.main(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("main$cssSelector", init)
