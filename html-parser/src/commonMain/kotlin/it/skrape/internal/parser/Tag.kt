package it.skrape.internal.parser

import it.skrape.internal.parser.nodes.*

/** Names are fixed. Each document keeps its own flags, including observed self-closing tags. */
internal data class Tag(
    val tagName: String,
    val normalName: String,
    val namespace: String,
    private var options: Int = 0,
    val parseSettings: ParseSettings = ParseSettings.htmlDefault,
) {
    constructor(tagName: String, namespace: String = Parser.NAMESPACE_HTML) :
        this(tagName, ParseSettings.normalName(tagName), namespace)

    fun set(option: Int) {
        options = options or option or KNOWN
    }

    fun setSeenSelfClose() {
        options = options or SEEN_SELF_CLOSE
    }

    fun has(option: Int): Boolean = options and option != 0
    fun isBlock(): Boolean = has(BLOCK)
    val isInline: Boolean get() = !isBlock()
    fun isEmpty(): Boolean = has(VOID)
    fun isKnownTag(): Boolean = has(KNOWN)
    fun isSelfClosing(): Boolean = has(SELF_CLOSE or VOID)
    fun shouldSelfClose(): Boolean = has(SEEN_SELF_CLOSE) || isKnownTag() && isSelfClosing()
    fun preserveWhitespace(): Boolean = has(PRESERVE_WHITESPACE)

    fun textState(): TokeniserState? = when {
        has(RC_DATA) -> TokeniserState.Rcdata
        has(DATA) -> TokeniserState.Rawtext
        else -> null
    }

    override fun toString(): String = tagName

    companion object {
        /** Tag option: the tag is known (specifically defined). */
        const val KNOWN = 1

        /** Tag option: the tag is a void tag (e.g. <img>). */
        const val VOID = 1 shl 1

        /** Tag option: the tag is a block tag (e.g. <div>, <p>). */
        const val BLOCK = 1 shl 2

        /** Tag option: block tag only holding inline tags (e.g. <p>); must also set BLOCK. */
        const val INLINE_CONTAINER = 1 shl 3

        /** Tag option: the tag can self-close (e.g. <foo />). */
        const val SELF_CLOSE = 1 shl 4

        /** Tag option: the tag has been seen self-closing in this parse. */
        const val SEEN_SELF_CLOSE = 1 shl 5

        /** Tag option: the tag preserves whitespace (e.g. <pre>). */
        const val PRESERVE_WHITESPACE = 1 shl 6

        /** Tag option: the tag is an RCDATA element (e.g. <title>, <textarea>). */
        const val RC_DATA = 1 shl 7

        /** Tag option: the tag is a DATA element (e.g. <style>, <script>). */
        const val DATA = 1 shl 8

        /** Resolve the name in [namespace], retaining the original spelling when requested by [settings]. */
        fun valueOf(
            tagName: String,
            namespace: String = Parser.NAMESPACE_HTML,
            settings: ParseSettings = ParseSettings.preserveCase,
        ): Tag = TagSet.html().valueOf(tagName, namespace, settings)
    }
}
