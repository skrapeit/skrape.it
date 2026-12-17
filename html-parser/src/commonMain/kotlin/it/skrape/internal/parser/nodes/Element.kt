package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag
import it.skrape.internal.parser.util.StringUtil

internal open class Element(
    val tag: Tag,
    baseUri: String?,
    internal var attributes: Attributes? = null,
) : Node() {
    constructor(tag: String, namespace: String = Parser.NAMESPACE_HTML) : this(Tag.valueOf(tag, namespace), null)

    init {
        if (baseUri != null && !StringUtil.isBlank(baseUri)) setBaseUri(baseUri)
    }

    // Most elements have zero or one child. Allocate a list on the second append or on demand.
    private var onlyChild: Node? = null
    internal var childList: ChildList? = null
        private set

    val childNodes: List<Node>
        get() = childList ?: if (onlyChild == null) emptyList() else ensureChildNodes()

    override fun nodeName(): String = tag.tagName
    override fun normalName(): String = tag.normalName
    override fun nodeValue(): String = wholeOwnText()
    override val baseUri: String get() = inheritedBaseUri()

    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) = writeOpeningTag(accum, out)
    override fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings) = writeClosingTag(accum, out)

    internal fun takeTemplateContent(fragment: TemplateContent) {
        if (fragment.childNodeSize() == 0) return
        check(fragment.host === this && childNodeSize() == 0)
        val source: Element = fragment
        childList = source.childList
        onlyChild = source.onlyChild
        source.childList = null
        source.onlyChild = null
        onlyChild?.parentRef = this
        childList?.forEach { it.parentRef = this }
    }

    fun ensureChildNodes(): ChildList = childList ?: ChildList().also { list ->
        onlyChild?.let(list::append)
        onlyChild = null
        childList = list
    }

    override fun childNodeSize(): Int = childList?.size ?: if (onlyChild == null) 0 else 1

    override fun childNode(index: Int): Node {
        if (index == 0) onlyChild?.let { return it }
        return childNodes[index]
    }

    fun appendChild(child: Node): Element {
        child.remove()
        child.parentRef = this
        if (onlyChild == null && childList == null) {
            onlyChild = child
            child.indexInParent = 0
        } else {
            ensureChildNodes().append(child)
        }
        return this
    }

    fun empty(): Element {
        onlyChild?.parentRef = null
        onlyChild = null
        childList?.forEach { it.parentRef = null }
        childList = null
        return this
    }
}
