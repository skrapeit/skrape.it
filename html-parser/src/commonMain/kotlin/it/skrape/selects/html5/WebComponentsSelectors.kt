package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<content>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.content(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("content$cssSelector", init)

/** Select `<shadow>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.shadow(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("shadow$cssSelector", init)

/** Select `<slot>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.slot(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("slot$cssSelector", init)

/** Select `<template>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.template(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("template$cssSelector", init)
