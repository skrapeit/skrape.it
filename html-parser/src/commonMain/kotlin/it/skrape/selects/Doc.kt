package it.skrape.selects

import com.fleeksoft.ksoup.nodes.Document
import com.fleeksoft.ksoup.nodes.Element
import it.skrape.SkrapeItDsl

@Suppress("TooManyFunctions")
@SkrapeItDsl
public class Doc internal constructor(
    private val document: Document,
    override var relaxed: Boolean = false,
) : DomTreeElement() {
    internal override val element: Element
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

    override fun makeDefault(cssSelector: String, relaxed: Boolean): DocElement {
        return super.makeDefault(cssSelector, this.relaxed)
    }
}
