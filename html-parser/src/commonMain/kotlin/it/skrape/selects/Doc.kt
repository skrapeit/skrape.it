package it.skrape.selects

import it.skrape.internal.parser.nodes.Document
import it.skrape.internal.parser.nodes.Element
import it.skrape.SkrapeItDsl

@Suppress("TooManyFunctions")
@SkrapeItDsl
public class Doc internal constructor(
    private val document: Document,
) : DomTreeElement() {
    override val element: Element
        get() = document

    /**
     * Get the (unencoded) text of all children of this element, including any newlines and spaces present in the
     * original.
     *
     * @return unencoded, un-normalized text
     * @see text
     */
    public val wholeText: String by lazy { document.wholeText() }

    public val titleText: String by lazy { document.title() }

    override val toCssSelector: String = ""
}
