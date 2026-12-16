@file:Suppress("TooManyFunctions")

package it.skrape.selects.html5

import it.skrape.selects.CssSelectable
import it.skrape.selects.CssSelector

/** Select `<button>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.button(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("button$cssSelector", init)

/** Select `<datalist>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.datalist(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("datalist$cssSelector", init)

/** Select `<fieldset>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.fieldset(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("fieldset$cssSelector", init)

/** Select `<form>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.form(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("form$cssSelector", init)

/** Select `<input>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.input(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("input$cssSelector", init)

/** Select `<label>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.label(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("label$cssSelector", init)

/** Select `<legend>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.legend(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("legend$cssSelector", init)

/** Select `<meter>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.meter(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("meter$cssSelector", init)

/** Select `<optgroup>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.optgroup(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("optgroup$cssSelector", init)

/** Select `<option>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.option(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("option$cssSelector", init)

/** Select `<output>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.output(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("output$cssSelector", init)

/** Select `<progress>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.progress(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("progress$cssSelector", init)

/** Select `<select>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.select(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("select$cssSelector", init)

/** Select `<textarea>` with an optional [cssSelector] suffix. See [CssSelectable.selection]. */
public fun <T> CssSelectable.textarea(cssSelector: String = "", init: CssSelector.() -> T): T =
    selection("textarea$cssSelector", init)
