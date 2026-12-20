package it.skrape.script.host

import it.skrape.browser.protocol.*
import it.skrape.internal.parser.nodes.*

internal fun Element.resourceRequest(destination: Destination): ResourceRequest {
    val mode = if (destination == Destination.MODULE || hasAttr("crossorigin")) RequestMode.CORS else RequestMode.NO_CORS
    val credentials = if (attr("crossorigin").equals("use-credentials", true)) Credentials.INCLUDE else Credentials.SAME_ORIGIN
    return ResourceRequest(
        destination, mode, credentials, nonce(), attr("integrity").replace('\r', ' ').replace('\n', ' '),
    )
}

private fun Element.nonce() = attr("nonce").takeIf { it.length <= 1024 && it.none { char -> char <= ' ' } }.orEmpty()

/** Headers apply from the start. A meta policy only restricts what follows its insertion. */
internal class PagePolicy(
    private var flags: String?,
    private val exchange: ((String, String) -> String)?,
) {
    val restrictEval: Boolean get() = 'e' in flags.orEmpty()
    private val styles = mutableMapOf<String, Boolean>()

    fun meta(element: Element): Boolean {
        if (!element.attr("http-equiv").equals("Content-Security-Policy", true)) return false
        val before = restrictEval
        flags = checkNotNull(exchange)("meta", element.attr("content"))
        styles.clear()
        return !before && restrictEval
    }

    fun allowForm(url: String) = 'f' !in flags.orEmpty() || checkNotNull(exchange)("form-action", url) == "1"
    fun allowBase(url: String) = 'b' !in flags.orEmpty() || checkNotNull(exchange)("base-uri", url) == "1"

    fun inline(element: Element, text: String, attribute: Boolean = false): Boolean {
        if (attribute && 'x' in flags.orEmpty()) return false
        val style = element.normalName() == "style"
        val flag = if (attribute) 'a' else if (style) 'c' else 's'
        if (flag !in flags.orEmpty()) return true
        val directive = when (flag) {
            'a' -> "style-src-attr"
            'c' -> "style-src-elem"
            else -> "script-src-elem"
        }
        val payload = element.nonce() + "\n" + text
        fun allowed() = checkNotNull(exchange)(directive, payload) == "1"
        return if (attribute && text.length <= 2048) styles.getOrPut(text, ::allowed) else allowed()
    }
}
