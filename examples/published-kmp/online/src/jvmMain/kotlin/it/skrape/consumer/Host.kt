package it.skrape.consumer

import it.skrape.browser.dom.DomBackend
import it.skrape.browser.dom.domBrowser

internal actual fun browser(args: Array<String>, allow: (String) -> Boolean): DomBackend =
    domBrowser(allowUrl = allow)

internal actual fun noChildren() {
    ProcessHandle.current().children().use { check(it.findAny().isEmpty) { "Unreaped worker" } }
}
