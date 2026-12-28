package it.skrape.internal.parser.nodes

import it.skrape.internal.dom.DomElement
import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag
import it.skrape.internal.parser.util.StringUtil

internal open class Element(
    val tag: Tag,
    baseUri: String?,
    internal var attributes: Attributes? = null,
) : ContainerNode(), DomElement {
    constructor(tag: String, namespace: String = Parser.NAMESPACE_HTML) : this(Tag.valueOf(tag, namespace), null)

    init {
        if (baseUri != null && !StringUtil.isBlank(baseUri)) setBaseUri(baseUri)
    }

    val parseSettings: ParseSettings get() = ownerDocument()?.parser()?.settings() ?: tag.parseSettings

    // Expose the read-only view directly, without allocating a second wrapper per match.
    override val tagName: String get() = tag.tagName
    override val normalizedTagName: String get() = tag.normalName
    override val text: String get() = text()
    override val ownText: String get() = ownText()
    override val wholeText: String get() = wholeText()
    override val textContent: String get() = textContent()
    override val html: String get() = html()
    override val outerHtml: String get() = outerHtml()
    override val cssSelector: String get() = cssSelector()
    override val attributeMap: Map<String, String> get() = attributes?.associate { it.key to it.value }.orEmpty()
    override val children: List<Element> get() = childNodes.filterIsInstance<Element>()
    override val parents: List<Element> get() = parents()
    override val siblings: List<Element> get() = siblingElements()
    override val subtree: Sequence<Element> get() = stream()

    override fun forEachChildNode(onText: (String) -> Unit, onElement: (DomElement) -> Unit) {
        repeat(childNodeSize()) { index ->
            when (val child = childNode(index)) {
                is TextNode -> onText(child.getWholeText())
                is Element -> onElement(child)
            }
        }
    }

    override fun descendants(css: String): Sequence<Element> = selectDescendants(css)
    override fun attribute(key: String): String? = attributeOrNull(key)
    override fun absoluteUrl(key: String): String = absUrl(key)
    override fun matchesHtml(expected: String): Boolean = matchesOuterFragment(expected)
    override fun matchesInnerHtml(expected: String): Boolean = matchesInnerFragment(expected)

    override fun nodeName(): String = tag.tagName
    override fun normalName(): String = tag.normalName
    override fun nodeValue(): String = wholeOwnText()
    override val baseUri: String get() = inheritedBaseUri()

    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) = writeOpeningTag(accum, out)
    override fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings) = writeClosingTag(accum, out)

    fun appendChild(child: Node): Element = apply {
        child.remove()
        appendDetached(child)
        child.parentRef = this
    }
}
