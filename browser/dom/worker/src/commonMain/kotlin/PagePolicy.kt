package it.skrape.script.host

import it.skrape.browser.protocol.*
import it.skrape.internal.parser.nodes.*

internal fun Element.credentials() =
    if (attr("crossorigin").equals("use-credentials", true)) Credentials.INCLUDE else Credentials.SAME_ORIGIN

internal fun Element.resourceRequest(destination: Destination): ResourceRequest {
    val mode = if (destination == Destination.MODULE || hasAttr("crossorigin")) RequestMode.CORS else RequestMode.NO_CORS
    return ResourceRequest(
        destination, mode, credentials(), nonce(), attr("integrity").replace('\r', ' ').replace('\n', ' '),
    )
}

private fun Element.nonce() = attr("nonce").takeIf { it.length <= 1024 && it.none { char -> char <= ' ' } }.orEmpty()

/** Headers apply from the start. A meta policy only restricts what follows its insertion. */
internal class PagePolicy(
    private var flags: String?,
    private val exchange: ((String, String) -> String)?,
) {
    val restrictWasm: Boolean get() = PolicyFlag.BLOCK_WASM in flags.orEmpty()
    val restrictEval: Boolean get() = PolicyFlag.BLOCK_EVAL in flags.orEmpty()
    private val styles = mutableMapOf<String, Boolean>()

    fun meta(element: Element): Boolean {
        val before = restrictEval to restrictWasm
        flags = checkNotNull(exchange)("meta", element.attr("content"))
        styles.clear()
        return before != (restrictEval to restrictWasm)
    }

    // A later head meta must not revoke styles already applied to the document.
    private val earlierStyles = mutableMapOf<Element, Pair<String, Boolean>>()

    fun preserveStyle(element: Element) {
        val text = element.data().ifEmpty { element.wholeText }
        earlierStyles[element] = text to inline(element, text)
    }

    fun allowForm(url: String) =
        PolicyFlag.FORM_ACTION !in flags.orEmpty() || checkNotNull(exchange)("form-action", url) == "1"
    fun allowBase(url: String) =
        PolicyFlag.BASE_URI !in flags.orEmpty() || checkNotNull(exchange)("base-uri", url) == "1"

    fun inline(element: Element, text: String, attribute: Boolean = false): Boolean {
        if (attribute && PolicyFlag.BLOCK_STYLE_ATTRIBUTES in flags.orEmpty()) return false
        val style = element.normalName() == "style"
        if (style && !attribute) earlierStyles[element]?.let {
            if (it.first == text) return it.second
            earlierStyles.remove(element)
        }
        val flag = when {
            attribute -> PolicyFlag.HASHED_STYLE_ATTRIBUTE
            style -> PolicyFlag.STYLE_ELEMENT
            else -> PolicyFlag.SCRIPT_ELEMENT
        }
        if (flag !in flags.orEmpty()) return true
        val directive = when (flag) {
            PolicyFlag.HASHED_STYLE_ATTRIBUTE -> "style-src-attr"
            PolicyFlag.STYLE_ELEMENT -> "style-src-elem"
            else -> "script-src-elem"
        }
        val payload = element.nonce() + "\n" + text
        fun allowed() = checkNotNull(exchange)(directive, payload) == "1"
        return if (attribute && text.length <= 2048) styles.getOrPut(text, ::allowed) else allowed()
    }
}
