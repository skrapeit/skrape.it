package it.skrape.internal.parser.nodes


import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.TextNode.Companion.lastCharIsWhitespace
import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag
import it.skrape.internal.parser.TokenQueue.Companion.escapeCssIdentifier

import it.skrape.internal.parser.select.*
import it.skrape.internal.parser.select.Collector.findFirst


/**
 * An HTML Element consists of a tag name, attributes, and child nodes (including text nodes and other elements).
 *
 *
 * From an Element, you can extract data, traverse the node graph, and manipulate the HTML.
 */

internal open class Element : Node {
    val tag: Tag

    private var validChildren = true
    // Keep a single text or element child inline until a second child or a mutable list is needed.
    private var onlyChild: Node? = null
    private var children: MutableList<Node>? = null
    val childNodes: List<Node>
        get() = children ?: if (onlyChild == null) emptyList() else ensureChildNodes()

    // field is nullable but all methods for attributes are non-null
    internal var attributes: Attributes? = null

    /**
     * Create a new, standalone element, in the specified namespace.
     * @param tag tag name
     * @param namespace namespace for this element
     */

    constructor(tag: String, namespace: String) : this(
        Tag.valueOf(
            tag,
            namespace,
            ParseSettings.preserveCase,
        ),
        null,
    )

    /**
     * Create a new, standalone element, in the HTML namespace.
     * @param tag tag name
     * @see .Element
     */

    constructor(tag: String) : this(tag, Parser.NAMESPACE_HTML)

    /**
     * Create a new, standalone Element. (Standalone in that it has no parent.)
     *
     * @param tag tag of this element
     * @param baseUri the base URI (optional, may be null to inherit from parent, or "" to clear parent's)
     * @param attributes initial attributes (optional, may be null)
     * @see #appendChild(Node)
     * @see #appendElement(String)
     */

    constructor(tag: Tag, baseUri: String?, attributes: Attributes?) {
        this.attributes = attributes
        this.tag = tag
        if (baseUri != null && !StringUtil.isBlank(baseUri)) setBaseUri(baseUri)
    }

    /**
     * Create a new Element from a Tag and a base URI.
     *
     * @param tag element tag
     * @param baseUri the base URI of this element. Optional, and will inherit from its parent, if any.
     * @see Tag.valueOf
     */

    constructor(tag: Tag, baseUri: String?) : this(tag, baseUri, null)

    // Transfer the existing list in one pass, without spreading large fragments into a vararg.
    internal fun takeTemplateContent(fragment: TemplateContent) {
        if (fragment.childNodeSize() == 0) return
        check(fragment.host === this && childNodeSize() == 0)
        children = fragment.ensureChildNodes()
        validChildren = fragment.hasValidChildren()
        val source: Element = fragment
        source.children = null
        for (child in childNodes) child.parentRef = this
    }

    public override fun ensureChildNodes(): MutableList<Node> {
        children?.let { return it }
        val list = ArrayList<Node>(2)
        onlyChild?.let(list::add)
        onlyChild = null
        children = list
        return list
    }

    override fun hasAttributes(): Boolean = attributes != null

    override fun attributes(): Attributes = attributes ?: Attributes().also { attributes = it }

    override fun baseUri(): String = searchUpForAttribute(this, BaseUriKey).orEmpty()

    override fun doSetBaseUri(baseUri: String?) {
        attributes().put(BaseUriKey, baseUri)
    }

    override fun childNodeSize(): Int = children?.size ?: if (onlyChild == null) 0 else 1

    override fun childNode(index: Int): Node {
        if (index == 0) onlyChild?.let { return it }
        return childNodes[index]
    }

    override fun nodeName(): String = tag.tagName
    fun tagName(): String = tag.tagName
    override fun normalName(): String = tag.normalName
    fun elementIs(normalName: String?, namespace: String): Boolean =
        tag.normalName == normalName && tag.namespace == namespace

    fun isBlock(): Boolean = tag.isBlock()

    /**
     * Get the `id` attribute of this element.
     *
     * @return The id attribute, if present, or an empty string if not.
     */
    fun id(): String {
        return if (attributes != null) attributes!!.getIgnoreCase("id") else ""
    }

    /**
     * Set an attribute value on this element. If this element already has an attribute with the
     * key, its value is updated; otherwise, a new attribute is added.
     *
     * @return this element
     */
    override fun attr(attributeKey: String, attributeValue: String?): Element {
        super.attr(attributeKey, attributeValue)
        return this
    }

    override fun parent(): Element? {
        return parentRef
    }

    /**
     * Get this element's parent and ancestors, up to the document root.
     * @return this element's stack of parents, starting with the closest first.
     */
    fun parents(): Elements {
        val parents = Elements()
        var parent = parent()
        while (parent != null && !parent.nameIs("#root")) {
            parents.add(parent)
            parent = parent.parent()
        }
        return parents
    }

    /**
     * Get the number of child nodes of this element that are elements.
     *
     *
     * This method works on the same filtered list like [.child]. Use [.childNodes] and [ ][.childNodeSize] to get the unfiltered Nodes (e.g. includes TextNodes etc.)
     *
     *
     * @return the number of child nodes that are elements
     * @see .children
     * @see .child
     */
    fun childrenSize(): Int {
        if (childNodeSize() == 0) return 0
        return childNodes.count { it is Element }
    }

    /**
     * Get this element's child elements.
     *
     *
     * This is effectively a filter on [.childNodes] to get Element nodes.
     *
     * @return child elements. If this element has no children, returns an empty list.
     * @see .childNodes
     */
    fun children(): Elements = childNodes.filterIsInstanceTo(Elements())

    /**
     * Returns a Stream of this Element and all of its descendant Elements. The stream has document order.
     * @return a stream of this element and its descendants.

     */
    fun stream(): Sequence<Element> {
        return nodeStream().filterIsInstance<Element>()
    }

    /**
     * Get this element's child text nodes. The list is unmodifiable but the text nodes may be manipulated.
     *
     *
     * This is effectively a filter on [.childNodes] to get Text nodes.
     * @return child text nodes. If this element has no text nodes, returns an
     * empty list.
     *
     * For example, with the input HTML: `<p>One <span>Two</span> Three <br> Four</p>` with the `p` element selected:
     *
     *  * `p.text()` = `"One Two Three Four"`
     *  * `p.ownText()` = `"One Three Four"`
     *  * `p.children()` = `Elements[<span>, <br>]`
     *  * `p.childNodes()` = `List<Node>["One ", <span>, " Three ", <br>, " Four"]`
     *  * `p.textNodes()` = `List<TextNode>["One ", " Three ", " Four"]`
     *
     */
    fun textNodes(): List<TextNode> {
        return childNodes.filterIsInstance<TextNode>()
    }

    /** Select matches in this subtree. A leading combinator is relative to this element. */
    fun select(cssQuery: String): Elements {
        return Selector.select(cssQuery, this)
    }

    /**
     * Finds the first Element that matches the supplied Evaluator, with this element as the starting context, or
     * `null` if none match.
     *
     * @param evaluator an element evaluator
     * @return the first matching element (walking down the tree, starting from this element), or `null` if none
     * match.
     */

    fun selectFirst(evaluator: Evaluator): Element? {
        return findFirst(evaluator, this)
    }

    /**
     * Insert a node to the end of this Element's children. The incoming node will be re-parented.
     *
     * @param child node to add.
     * @return this Element, for chaining
     */
    fun appendChild(child: Node): Element {
        child.remove()
        child.parentRef = this
        if (onlyChild == null && children == null) {
            onlyChild = child
            child.indexInParent = 0
        } else {
            val list = ensureChildNodes()
            child.indexInParent = list.size
            list.add(child)
        }
        return this
    }

    /**
     * Create a new element by tag name and namespace, add it as this Element's last child.
     *
     * @param tagName the name of the tag (e.g. `div`).
     * @param namespace the namespace of the tag (e.g. [Parser.NAMESPACE_HTML])
     * @return the new element, in the specified namespace
     */
    fun appendElement(tagName: String, namespace: String = tag.namespace): Element {
        val parser = ownerDocument()?.parser() ?: Parser.htmlParser()
        val child = Element(parser.tagSet().valueOf(tagName, namespace, parser.settings()), baseUri())
        appendChild(child)
        return child
    }

    /**
     * Remove all the element's child nodes. Any attributes are left as-is. Each child node has its parent set to
     * `null`.
     * @return this element
     */
    override fun empty(): Element {
        onlyChild?.parentRef = null
        onlyChild = null
        children?.forEach { it.parentRef = null }
        children = null
        validChildren = true
        return this
    }

    /**
     * Gets an #id selector for this element, if it has a unique ID. Otherwise, returns an empty string.
     *
     * @param ownerDoc the document that owns this element, if there is one
     */
    private fun uniqueIdSelector(ownerDoc: Document?): String {
        val id = id()
        if (id.isNotEmpty()) { // check if the ID is unique and matches this
            val idSel = "#" + escapeCssIdentifier(id)
            if (ownerDoc != null) {
                val els = ownerDoc.select(idSel)
                if (els.size == 1 && els[0] === this) return idSel
            } else {
                return idSel
            }
        }
        return EMPTY_STRING
    }

    /**
     * Get a CSS selector that will uniquely select this element.
     *
     * If the element has an ID, returns #id; otherwise returns the parent (if any) CSS selector, followed by
     * {@literal '>'}, followed by a unique selector for the element (tag.class.class:nth-child(n)).
     *
     * @return the CSS Path that can be used to retrieve the element in a selector.
     */
    fun cssSelector(): String {
        val ownerDoc = ownerDocument()
        var idSel = uniqueIdSelector(ownerDoc)
        if (idSel.isNotEmpty()) return idSel

        // No unique ID, work up the parent stack and find either a unique ID to hang from, or just a GP > Parent > Child chain
        val selector = StringBuilder()
        var el: Element? = this
        while (el != null && el !is Document) {
            idSel = el.uniqueIdSelector(ownerDoc)
            if (idSel.isNotEmpty()) {
                selector.insert(0, idSel)
                break // found a unique ID to use as ancestor; stop
            }
            selector.insert(0, el.cssSelectorComponent())
            el = el.parent()
        }
        return selector.toString()
    }

    private fun cssSelectorComponent(): String {
        // Escape tagname, and translate HTML namespace ns:tag to CSS namespace syntax ns|tag
        val tagName: String = escapeCssIdentifier(tagName()).replace("\\:", "|")
        val selector = StringBuilder().append(tagName)

        val classes = classNames().joinToString(".") { escapeCssIdentifier(it) }
        if (classes.isNotEmpty()) selector.append('.').append(classes)
        val parent: Element? = parent()
        if (parent == null || parent is Document) {
            // don't add Document to selector, as will always have a html node
            return selector.toString()
        }
        selector.insert(0, " > ")
        if (parent.select(selector.toString()).size > 1) {
            selector.append(":nth-child(${elementSiblingIndex() + 1})")
        }
        return selector.toString()
    }

    /**
     * Get sibling elements. If the element has no sibling elements, returns an empty list. An element is not a sibling
     * of itself, so will not be included in the returned list.
     * @return sibling elements
     */
    fun siblingElements(): Elements {
        val siblings = Elements()
        val parent = parentRef ?: return siblings
        for (child in parent.childNodes) if (child is Element && child !== this) siblings.add(child)
        return siblings
    }

    fun firstElementSibling(): Element? = parentRef?.firstElementChild() ?: this

    /** Text and comment nodes count towards siblingIndex but not towards CSS positions. */
    fun elementSiblingIndex(): Int {
        val parent = parentRef ?: return 0
        return (0 until siblingIndex()).count { parent.childNode(it) is Element }
    }

    /**
     * Gets the first child of this Element that is an Element, or `null` if there is none.
     * @return the first Element child node, or null.
     * @see .firstChild
     * @see .lastElementChild
     */
    fun firstElementChild(): Element? {
        val size = childNodes.size
        for (i in 0..<size) {
            val node: Node = childNodes[i]
            if (node is Element) return node
        }
        return null
    }

    /**
     * Gets the last child of this Element that is an Element, or @{code null} if there is none.
     * @return the last Element child node, or null.
     * @see .lastChild
     * @see .firstElementChild
     */
    fun lastElementChild(): Element? {
        for (i in childNodes.indices.reversed()) {
            val node: Node = childNodes[i]
            if (node is Element) return node
        }
        return null
    }
    // DOM type methods

    fun getAllElements(): Elements = Collector.collect(Evaluator.AllElements, this)

    /**
     * Gets the **normalized, combined text** of this element and all its children. Whitespace is normalized and
     * trimmed.
     *
     * For example, given HTML `<p>Hello  <b>there</b> now! </p>`, `p.text()` returns `"Hello there
     * now!"`
     *
     * If you do not want normalized text, use [.wholeText]. If you want just the text of this node (and not
     * children), use [.ownText]
     *
     * Note that this method returns the textual content that would be presented to a reader. The contents of data
     * nodes (such as `<script>` tags) are not considered text. Use [.data] or [.html] to retrieve
     * that content.
     *
     * @return decoded, normalized text, or empty string if none.
     * @see .wholeText
     * @see .ownText
     * @see .textNodes
     */
    fun text(): String {
        // Reuse an already normalized text leaf. This also avoids retaining a second copy per link.
        val leaf = onlyChild
        if (leaf is TextNode) {
            val text = leaf.getWholeText()
            if (text.none { StringUtil.isActuallyWhitespace(it.code) || StringUtil.isInvisibleChar(it.code) }) {
                return text.trim()
            }
        }
        return buildString { TextAccumulator(this).traverse(this@Element) }.trim()
    }

    private class TextAccumulator(private val accum: StringBuilder) : NodeVisitor {
        override fun head(
            node: Node,
            depth: Int,
        ) {
            if (node is TextNode) {
                appendNormalisedText(accum, node)
            } else if (node is Element) {
                if (accum.isNotEmpty() &&
                    (node.isBlock() || node.nameIs("br")) &&
                    !lastCharIsWhitespace(accum)
                ) {
                    accum.append(' ')
                }
            }
        }

        override fun tail(node: Node, depth: Int) {
            // make sure there is a space between block tags and immediately following text nodes or inline elements <div>One</div>Two should be "One Two".
            if (node is Element && !node.tag.isInline()) {
                val next: Node? = node.nextSibling()
                val inline = next is TextNode || next is Element && next.tag.isInline()
                if (inline && !lastCharIsWhitespace(accum)) {
                    accum.append(' ')
                }
            }
        }
    }

    /**
     * Get the non-normalized, decoded text of this element and its children, including only any newlines and spaces
     * present in the original source.
     * @return decoded, non-normalized text
     * @see .text
     * @see .wholeOwnText
     */
    fun wholeText(): String {
        return wholeTextOf(nodeStream())
    }

    /**
     * An Element's nodeValue is its whole own text.
     */
    override fun nodeValue(): String {
        return wholeOwnText()
    }

    /**
     * Get the non-normalized, decoded text of this element, <b>not including</b> any child elements, including any
     * newlines and spaces present in the original source.
     * @return decoded, non-normalized text that is a direct child of this Element
     * @see .text
     * @see .wholeText
     * @see .ownText
     */
    fun wholeOwnText(): String {
        return wholeTextOf(childNodes().asSequence())
    }

    /**
     * Gets the (normalized) text owned by this element only; does not get the combined text of all children.
     *
     *
     * For example, given HTML `<p>Hello <b>there</b> now!</p>`, `p.ownText()` returns `"Hello now!"`,
     * whereas `p.text()` returns `"Hello there now!"`.
     * Note that the text within the `b` element is not returned, as it is not a direct child of the `p` element.
     *
     * @return decoded text, or empty string if none.
     * @see .text
     * @see .textNodes
     */
    fun ownText(): String = buildString { ownText(this) }.trim()

    private fun ownText(accum: StringBuilder) {
        for (i in 0 until childNodeSize()) {
            val child: Node = childNodes[i]
            if (child is TextNode) {
                appendNormalisedText(accum, child)
            } else if (child.nameIs("br") && !lastCharIsWhitespace(accum)) {
                accum.append(" ")
            }
        }
    }

    /**
     * Get the combined data of this element. Data is e.g. the inside of a `<script>` tag. Note that data is NOT the
     * text of the element. Use [.text] to get the text that would be visible to a user, and `data()`
     * for the contents of scripts, comments, CSS styles, etc.
     *
     * @return the data, or empty string if none
     *
     * @see .dataNodes
     */
    fun data(): String = buildString {
        traverse { node, _ ->
            when (node) {
                is DataNode -> append(node.getWholeData())
                is Comment -> append(node.getData())
                is CDataNode -> append(node.getWholeText())
            }
        }
    }

    /**
     * Gets the literal value of this element's "class" attribute, which may include multiple class names, space
     * separated. (E.g. on `<div class="header gray">` returns, "`header gray`")
     * @return The literal class attribute, or **empty string** if no class attribute set.
     */
    fun className(): String {
        return attr("class").trim()
    }

    private fun classNames(): Set<String> = ClassSplit.split(className()).filterTo(linkedSetOf()) { it.isNotEmpty() }

    /**
     * Tests if this element has a class. Case-insensitive.
     * @param className name of class to check for
     * @return true if it does, false if not
     */
    // performance sensitive
    fun hasClass(className: String): Boolean {
        val classAttr = attributes?.getIgnoreCase("class") ?: return false
        val len = classAttr.length
        val wantLen = className.length
        if (len == 0 || len < wantLen) {
            return false
        }

        // if both lengths are equal, only need compare the className with the attribute
        if (len == wantLen) {
            return className.equals(classAttr, ignoreCase = true)
        }

        // otherwise, scan for whitespace and compare regions (with no string or arraylist allocations)
        var inClass = false
        var start = 0
        for (i in 0 until len) {
            if (classAttr[i].isWhitespace()) {
                if (inClass) {
                    // white space ends a class name, compare it with the requested one, ignore case
                    if (i - start == wantLen &&
                        classAttr.regionMatches(
                            start,
                            className,
                            0,
                            wantLen,
                            ignoreCase = true,
                        )
                    ) {
                        return true
                    }
                    inClass = false
                }
            } else {
                if (!inClass) {
                    // we're in a class name : keep the start of the substring
                    inClass = true
                    start = i
                }
            }
        }

        // check the last entry
        return if (inClass && len - start == wantLen) {
            classAttr.regionMatches(start, className, 0, wantLen, ignoreCase = true)
        } else {
            false
        }
    }

    override fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings) {
        val tagName = safeTagName(out.syntax)
        accum.append('<').append(tagName)
        attributes?.html(accum, out)

        if (serializationTarget().childNodes.isEmpty()) {
            val xmlMode = out.syntax == Document.OutputSettings.Syntax.XML || tag.namespace != Parser.NAMESPACE_HTML
            if (xmlMode && tag.shouldSelfClose()) {
                accum.append(" />")
            } else if (!xmlMode && tag.isEmpty()) {
                accum.append('>')
            } else {
                accum.append("></").append(tagName).append('>')
            }
        } else {
            accum.append('>')
        }
    }

    override fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings) {
        if (serializationTarget().childNodes.isNotEmpty())
            accum.append("</").append(safeTagName(out.syntax)).append('>')
        // if empty, we have already closed in htmlHead
    }

    /* If XML syntax, normalizes < to _ in tag name. */
    private fun safeTagName(syntax: Document.OutputSettings.Syntax): String? {
        return if (syntax == Document.OutputSettings.Syntax.XML) Attribute.getValidKey(tagName(), syntax) else tagName()
    }

    /**
     * Retrieves the element's inner HTML. E.g. on a `<div>` with one empty `<p>`, would return
     * `<p></p>`. (Whereas [.outerHtml] would return `<div><p></p></div>`.)
     *
     * @return String of HTML.
     * @see .outerHtml
     */
    fun html(): String {
        val html = buildString { html(this) }
        return if (outputSettings.prettyPrint) html.trim { it <= ' ' } else html
    }

    override fun <T : Appendable> html(appendable: T): T {
        var child = serializationTarget().firstChild()
        if (child != null) {
            val printer = Printer.printerFor(child, appendable)
            while (child != null) {
                printer.traverse(child)
                child = child.nextSibling()
            }
        }
        return appendable
    }

    override fun root(): Element {
        return super.root() as Element // probably a document, but always at least an element
    }

    fun reindexChildren() {
        val size: Int = childNodes.size
        for (i in 0..<size) {
            childNodes[i].indexInParent = i
        }
        validChildren = true
    }

    fun invalidateChildren() {
        validChildren = false
    }

    fun hasValidChildren(): Boolean {
        return validChildren
    }

    companion object {
        private val ClassSplit: Regex = Regex("\\s+")
        val BaseUriKey: String = Attributes.internalKey("baseUri")

        fun searchUpForAttribute(start: Element, key: String): String? {
            var el: Element? = start
            while (el != null) {
                val attributes = el.attributes
                if (attributes != null && attributes.hasKey(key)) return attributes[key]
                el = el.parent()
            }
            return null
        }

        private fun wholeTextOf(nodeStream: Sequence<Node>): String {
            return nodeStream.joinToString("") { node ->
                when {
                    node is TextNode -> node.getWholeText()
                    node.nameIs("br") -> "\n"
                    else -> ""
                }
            }
        }

        private fun appendNormalisedText(
            accum: StringBuilder,
            textNode: TextNode,
        ) {
            val text: String = textNode.getWholeText()
            if (preserveWhitespace(textNode.parentRef) || textNode is CDataNode) {
                accum.append(text)
            } else {
                StringUtil.appendNormalisedWhitespace(
                    accum,
                    text,
                    lastCharIsWhitespace(accum),
                )
            }
        }

        fun preserveWhitespace(node: Node?): Boolean {
            var element = node as? Element
            var depth = 0
            while (element != null && depth++ < 6) {
                if (element.tag.preserveWhitespace()) return true
                element = element.parent()
            }
            return false
        }
    }
}
