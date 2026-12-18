package it.skrape.selects

import it.skrape.SkrapeItDsl
import it.skrape.internal.dom.DomDocument
import it.skrape.internal.dom.DomElement

@Suppress("TooManyFunctions")
@SkrapeItDsl
public class Doc internal constructor(
    document: DomDocument,
) : DomTreeElement() {
    override val element: DomElement = document

    /**
     * Get the (unencoded) text of all children of this element, including any newlines and spaces present in the
     * original.
     *
     * @return unencoded, un-normalized text
     * @see text
     */
    public val wholeText: String by lazy { document.wholeText }

    public val titleText: String by lazy { document.titleText }

    override val toCssSelector: String = ""
}
