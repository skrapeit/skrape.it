package it.skrape.selects

import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.select.Elements
import it.skrape.internal.parser.select.Selector
import it.skrape.SkrapeException

public abstract class DomTreeElement internal constructor() : CssSelectable() {
    internal abstract val element: Element

    /**
     * Gets the combined text of this element and all its children. Whitespace is normalized and trimmed.
     * <p>
     * For example, given HTML `<p>Hello <b>there</b> now! </p>`, `p.text()` returns `"Hello there now!"`
     *
     * @return unencoded, normalized text, or empty string if none.
     * @see #wholeText() if you don't want the text to be normalized.
     * @see #ownText()
     * @see #textNodes()
     */
    public val text: String by lazy { element.text() }

    /**
     * Retrieves the element's inner HTML. E.g. on a `<div>` with one empty `<p>`, would return
     * `<p></p>`. (Whereas [outerHtml] would return `<div><p></p></div>`.)
     * @return String of HTML.
     * @see outerHtml
     */
    public val html: String get() = details.html

    /**
     * Get the outer HTML of this node. For example, on a `p` element, may return `<p>Para</p>`.
     * @return outer HTML
     * @see html
     * @see text
     */
    public val outerHtml: String get() = details.outerHtml

    /**
     * Find all elements in the document.
     * @return List<DocElement>
     */
    public val allElements: List<DocElement> get() = details.allElements

    /**
     * Get this element's child elements.
     * @return List<DocElement> of child elements. If this element has no children, returns an empty list.
     */
    public val children: List<DocElement> get() = details.children

    /**
     * Get this element's child elements.
     * @return T
     */
    public fun <T> children(init: List<DocElement>.() -> T): T = children.init()

    /** Returns present values, including empty values, in document order. */
    public fun eachAttribute(attributeKey: String): List<String> = allElements.eachAttribute(attributeKey)

    public val eachHref: List<String> get() = details.eachHref

    public val eachSrc: List<String> get() = details.eachSrc

    /** Every element with an href, including this element, in document order. */
    public val links: List<Link> get() = Elements(element).collectLinks()

    /** Every img with a src, including this element, in document order. */
    public val images: List<Image> get() = Elements(element).collectImages()

    override val searchRoot: DomTreeElement get() = this

    internal fun applySelector(rawCssSelector: String): List<DocElement> {
        if (rawCssSelector.isEmpty()) return allElements
        return selectChildren(rawCssSelector) { select(rawCssSelector) }.map(::DocElement)
    }

    internal fun selectFirst(rawCssSelector: String): DocElement? {
        if (rawCssSelector.isEmpty()) return allElements.firstOrNull()
        return selectChildren(rawCssSelector) { selectFirst(rawCssSelector) }?.let(::DocElement)
    }

    private inline fun <T> selectChildren(selector: String, lookup: Elements.() -> T): T = try {
        element.children().lookup()
    } catch (error: Selector.SelectorParseException) {
        throw InvalidSelectorException(selector, error)
    }

    // A broad selector can match hundreds of thousands of nodes. Allocate derived caches on first use.
    private val details by lazy { Details() }

    private inner class Details {
        val html: String by lazy { element.html() }
        val outerHtml: String by lazy { element.outerHtml() }
        val allElements: List<DocElement> by lazy {
            element.getAllElements().map(::DocElement)
        }
        val children: List<DocElement> by lazy {
            element.children().map(::DocElement)
        }
        val eachHref: List<String> by lazy { eachAttribute("href") }
        val eachSrc: List<String> by lazy { eachAttribute("src") }
    }

    override fun toString(): String = element.toString()
}

public class InvalidSelectorException(public val selector: String, cause: Throwable) :
    SkrapeException("Invalid CSS selector \"$selector\"", cause)

public open class ElementNotFoundException : SkrapeException {
    public constructor(selector: String, tag: String = "") : super("Could not find element \"$tag$selector\"")

    internal constructor(selector: String, index: Int, count: Int) :
        super("Could not find index $index for \"$selector\", found $count matches")
}
