package it.skrape.browser.dom

import it.skrape.browser.BrowserActions
import kotlin.uuid.Uuid

/** A single-use reference to a control in one live desktop DOM document. Keep it local to the session. */
public class DomFilledControl internal constructor(internal val ticket: String)

/**
 * Fill the text control with this unique bare [id] in one worker action. Start with an ASCII letter
 * followed by up to 63 ASCII letters, digits, underscores or hyphens. A missing or ambiguous target
 * fails the exchange.
 * The returned reference can be used after the snapshot succeeds, including in a later exchange.
 * The matching worker must support guarded input. The [value] is encoded as literal text.
 *
 * @throws IllegalArgumentException if [id] is outside this syntax.
 */
public fun BrowserActions.fillForEnter(id: String, value: String): DomFilledControl {
    require(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}").matches(id)) { "Expected a simple element ID" }
    val control = DomFilledControl(Uuid.random().toString())
    javascript("fillForEnter(${control.ticket.jsLiteral()},${id.jsLiteral()},${value.jsLiteral()})")
    return control
}

/**
 * Send Enter only if [control] is still focused and connected in the same form and document.
 * A stale reference fails the exchange. No key is sent to another control.
 */
public fun BrowserActions.pressEnter(control: DomFilledControl): Unit =
    javascript("enterControl(${control.ticket.jsLiteral()})")
