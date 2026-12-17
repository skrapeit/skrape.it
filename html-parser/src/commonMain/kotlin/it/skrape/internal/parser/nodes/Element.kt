package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.helper.Validate.isTrue
import it.skrape.internal.parser.util.Normalizer

import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.NodeUtils.outputSettings
import it.skrape.internal.parser.nodes.NodeUtils.parser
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
    var tag: Tag
        protected set
    private var _baseUri: String? = null // just for clone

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

    constructor(tag: String) : this(tag, Parser.NamespaceHtml)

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
        _baseUri = baseUri
        if (!StringUtil.isBlank(baseUri)) this.setBaseUri(baseUri!!)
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
        for (child in childNodes) child._parentNode = this
    }

    public override fun ensureChildNodes(): MutableList<Node> {
        children?.let { return it }
        val list = ArrayList<Node>(2)
        onlyChild?.let(list::add)
        onlyChild = null
        children = list
        return list
    }

    override fun hasAttributes(): Boolean {
        return attributes != null
    }

    override fun attributes(): Attributes {
        if (attributes == null) {
            // not using hasAttributes, as doesn't clear warning
            attributes = Attributes()
        }
        return attributes!!
    }

    override fun baseUri(): String {
        val baseUri = searchUpForAttribute(this, BaseUriKey)
        return baseUri ?: ""
    }

    override fun doSetBaseUri(baseUri: String?) {
        attributes().put(BaseUriKey, baseUri)
    }

    override fun childNodeSize(): Int = children?.size ?: if (onlyChild == null) 0 else 1

    override fun childNode(index: Int): Node {
        if (index == 0) onlyChild?.let { return it }
        return childNodes[index]
    }

    override fun nodeName(): String {
        return tag.tagName
    }

    /**
     * Get the name of the tag for this element. E.g. `div`. If you are using [ case preserving parsing][ParseSettings.preserveCase], this will return the source's original case.
     *
     * @return the tag name
     */
    fun tagName(): String {
        return tag.tagName
    }

    /**
     * Get the normalized name of this Element's tag. This will always be the lower-cased version of the tag, regardless
     * of the tag case preserving setting of the parser. For e.g., `<DIV>` and `<div>` both have a
     * normal name of `div`.
     * @return normal name
     */
    override fun normalName(): String {
        return tag.normalName()
    }

    /**
     * Test if this Element has the specified normalized name, and is in the specified namespace.
     * @param normalName a normalized element name (e.g. `div`).
     * @param namespace the namespace
     * @return true if the element's normal name matches exactly, and is in the specified namespace
     */
    fun elementIs(
        normalName: String?,
        namespace: String,
    ): Boolean {
        return tag.normalName() == normalName && tag.namespace() == namespace
    }

    /**
     * Change (rename) the tag of this element. For example, convert a `<span>` to a `<div>` with
     * `el.tagName("div");`.
     *
     * @param tagName new tag name for this element
     * @param namespace the new namespace for this element
     * @return this element, for chaining
     * @see Elements.tagName
     */

    /**
     * Get the Tag for this element.
     *
     * @return the tag object
     */
    fun tag(): Tag {
        return tag
    }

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
        return _parentNode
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
    fun children(): Elements {
        return Elements(childElementsList())
    }

    fun childElementsList(): List<Element> = childNodes.filterIsInstance<Element>()

    /**
     * Returns a Stream of this Element and all of its descendant Elements. The stream has document order.
     * @return a stream of this element and its descendants.

     */
    fun stream(): Sequence<Element> {
        return NodeUtils.stream(this, Element::class)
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

    /**
     * Find elements that match the {@link Selector} CSS query, with this element as the starting context. Matched elements
     * may include this element, or any of its descendents.
     * <p>If the query starts with a combinator (e.g. {@code *} or {@code >}), that will combine to this element.</p>
     * <p>This method is generally more powerful to use than the DOM-type {@code getElementBy*} methods, because
     * multiple filters can be combined, e.g.:</p>
     * <ul>
     * <li>{@code el.select("a[href]")} - finds links ({@code a} tags with {@code href} attributes)</li>
     * <li>{@code el.select("a[href*=example.com]")} - finds links pointing to example.com (loosely)</li>
     * <li>{@code el.select("* div")} - finds all divs that descend from this element (and excludes this element)</li>
     * <li>{@code el.select("> div")} - finds all divs that are direct children of this element (and excludes this element)</li>
     * </ul>
     * <p>See the query syntax documentation in {@link Selector}.</p>
     * <p>Also known as {@code querySelectorAll()} in the Web DOM.</p>
     *
     * @param cssQuery a {@link Selector} CSS-like query
     * @return an {@link Elements} list containing elements that match the query (empty if none match)
     * @see Selector selector query syntax
     * @see #select(Evaluator)
     * @throws Selector.SelectorParseException (unchecked) on an invalid CSS query.
     */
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
     * @see .prependChild
     * @see .insertChildren
     */
    fun appendChild(child: Node): Element {
        // was - Node#addChildren(child). short-circuits an array create and a loop.
        reparentChild(child)
        if (onlyChild == null && children == null) {
            onlyChild = child
            child._siblingIndex = 0
        } else {
            val list = ensureChildNodes()
            child._siblingIndex = list.size
            list.add(child)
        }
        return this
    }

    /**
     * Add a node to the start of this element's children.
     *
     * @param child node to add.
     * @return this element, so that you can add more child nodes or elements.
     */
    fun prependChild(child: Node): Element {
        addChildren(0, child)
        return this
    }

    /**
     * Inserts the given child nodes into this element at the specified index. Current nodes will be shifted to the
     * right. The inserted nodes will be moved from their current parent. To prevent moving, copy the nodes first.
     *
     * @param index 0-based index to insert children at. Specify `0` to insert at the start, `-1` at the
     * end
     * @param children child nodes to insert
     * @return this element, for chaining.
     */
    fun insertChildren(index: Int, children: Collection<Node>): Element {
        var calculatedIndex = index
        val currentSize = childNodeSize()
        if (calculatedIndex < 0) calculatedIndex += currentSize + 1 // roll around
        isTrue(calculatedIndex >= 0 && calculatedIndex <= currentSize, "Insert position out of bounds.")
        addChildren(calculatedIndex, *children.toTypedArray())
        return this
    }

    /**
     * Create a new element by tag name and namespace, add it as this Element's last child.
     *
     * @param tagName the name of the tag (e.g. `div`).
     * @param namespace the namespace of the tag (e.g. [Parser.NamespaceHtml])
     * @return the new element, in the specified namespace
     */
    fun appendElement(tagName: String, namespace: String = tag.namespace()): Element {
        val parser: Parser = parser(this)
        val child = Element(parser.tagSet().valueOf(tagName, namespace, parser.settings()), baseUri())
        appendChild(child)
        return child
    }

    /**
     * Create a new element by tag name and namespace, and add it as this Element's first child.
     *
     * @param tagName the name of the tag (e.g. {@code div}).
     * @param namespace the namespace of the tag (e.g. {@link Parser#NamespaceHtml})
     * @return the new element, in the specified namespace
     */
    fun prependElement(tagName: String, namespace: String = tag.namespace()): Element {
        val parser = parser(this)
        val child = Element(parser.tagSet().valueOf(tagName, namespace, parser.settings()), baseUri())
        prependChild(child)
        return child
    }

    /**
     * Create and prepend a new TextNode to this element.
     *
     * @param text the decoded text to add
     * @return this element
     */
    fun prependText(text: String): Element {
        val node = TextNode(text)
        prependChild(node)
        return this
    }

    /**
     * Add inner HTML to this element. The supplied HTML will be parsed, and each node appended to the end of the children.
     * @param html HTML to add inside this element, after the existing HTML
     * @return this element
     * @see .html
     */
    fun append(html: String): Element {
        val nodes: List<Node> = parser(this).parseFragmentInput(html, this, baseUri())
        addChildren(*nodes.toTypedArray())
        return this
    }

    /**
     * Remove all the element's child nodes. Any attributes are left as-is. Each child node has its parent set to
     * `null`.
     * @return this element
     */
    override fun empty(): Element {
        // Detach each of the children -> parent links:

        // Detach each of the children -> parent links:
        val size = childNodes.size
        for (i in 0..<size) childNodes[i]._parentNode = null
        children?.clear()
        return this
    }

    /**
     * Gets an #id selector for this element, if it has a unique ID. Otherwise, returns an empty string.
     *
     * @param ownerDoc the document that owns this element, if there is one
     */
    private fun uniqueIdSelector(ownerDoc: Document?): String {
        val id = id()
        if (!id.isEmpty()) { // check if the ID is unique and matches this
            val idSel = "#" + escapeCssIdentifier(id)
            if (ownerDoc != null) {
                val els = ownerDoc.select(idSel)
                if (els.size == 1 && els[0] === this) return idSel
            } else {
                return idSel
            }
        }
        return EmptyString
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
        if (!idSel.isEmpty()) return idSel

        // No unique ID, work up the parent stack and find either a unique ID to hang from, or just a GP > Parent > Child chain
        val selector: StringBuilder = StringUtil.borrowBuilder()
        var el: Element? = this
        while (el != null && el !is Document) {
            idSel = el.uniqueIdSelector(ownerDoc)
            if (!idSel.isEmpty()) {
                selector.insert(0, idSel)
                break // found a unique ID to use as ancestor; stop
            }
            selector.insert(0, el.cssSelectorComponent())
            el = el.parent()
        }
        return StringUtil.releaseBuilder(selector)
    }

    private fun cssSelectorComponent(): String {
        // Escape tagname, and translate HTML namespace ns:tag to CSS namespace syntax ns|tag
        val tagName: String = escapeCssIdentifier(tagName()).replace("\\:", "|")
        val selector: StringBuilder = StringUtil.borrowBuilder().append(tagName)

        val classes = classNames().joinToString(".") { escapeCssIdentifier(it) }
        if (classes.isNotEmpty()) selector.append('.').append(classes)
        val parent: Element? = parent()
        if (parent == null || parent is Document) {
            // don't add Document to selector, as will always have a html node
            return StringUtil.releaseBuilder(selector)
        }
        selector.insert(0, " > ")
        if (parent.select(selector.toString()).size > 1) {
            selector.append(":nth-child(${elementSiblingIndex() + 1})")
        }
        return StringUtil.releaseBuilder(selector)
    }

    /**
     * Get sibling elements. If the element has no sibling elements, returns an empty list. An element is not a sibling
     * of itself, so will not be included in the returned list.
     * @return sibling elements
     */
    fun siblingElements(): Elements {
        if (_parentNode == null) return Elements()
        val elements = (_parentNode as Element).childElementsList()
        val siblings = Elements()
        for (el in elements) if (el != this) siblings.add(el)
        return siblings
    }

    /**
     * Gets the first Element sibling of this element. That may be this element.
     * @return the first sibling that is an element (aka the parent's first element child)
     */
    fun firstElementSibling(): Element? {
        val parent: Element? = parent()
        return if (parent != null) {
            parent.firstElementChild()
        } else {
            this // orphan is its own first sibling
        }
    }

    /**
     * Get the list index of this element in its element sibling list. I.e. if this is the first element
     * sibling, returns 0.
     * @return position in element sibling list
     */
    fun elementSiblingIndex(): Int {
        val parent: Element? = parent()
        return if (parent == null) {
            0
        } else {
            indexInList(
                this,
                parent.childElementsList(),
            )
        }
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

    fun getAllElements(): Elements = Collector.collect(Evaluator.AllElements(), this)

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
        val accum: StringBuilder = StringUtil.borrowBuilder()
        TextAccumulator(accum).traverse(this)
        return StringUtil.releaseBuilder(accum).trim()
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
        return wholeTextOf(childNodes().asSequence());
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
    fun ownText(): String {
        val sb: StringBuilder = StringUtil.borrowBuilder()
        ownText(sb)
        return StringUtil.releaseBuilder(sb).trim()
    }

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
    fun data(): String {
        val sb: StringBuilder = StringUtil.borrowBuilder()
        traverse { childNode, depth ->
            when (childNode) {
                is DataNode -> {
                    sb.append(childNode.getWholeData())
                }

                is Comment -> {
                    sb.append(childNode.getData())
                }

                is CDataNode -> {
                    // this shouldn't really happen because the html parser won't see the cdata as anything special when parsing script.
                    // but in case another type gets through.
                    sb.append(childNode.getWholeText())
                }
            }
        }
        return StringUtil.releaseBuilder(sb)
    }

    /**
     * Gets the literal value of this element's "class" attribute, which may include multiple class names, space
     * separated. (E.g. on `<div class="header gray">` returns, "`header gray`")
     * @return The literal class attribute, or **empty string** if no class attribute set.
     */
    fun className(): String {
        return attr("class").trim()
    }

    /**
     * Get each of the element's class names. E.g. on element `<div class="header gray">`,
     * returns a set of two elements `"header", "gray"`. Note that modifications to this set are not pushed to
     * the backing `class` attribute; use the [.classNames] method to persist them.
     * @return set of classnames, empty if no class attribute
     */
    fun classNames(): MutableSet<String> {
        val names: List<String> = ClassSplit.split(className())
        val classNames: MutableSet<String> =
            LinkedHashSet(names)
        classNames.remove("") // if classNames() was empty, would include an empty class
        return classNames
    }

    /**
     * Set the element's `class` attribute to the supplied class names.
     * @param classNames set of classes
     * @return this element, for chaining
     */
    fun classNames(classNames: Set<String>): Element {
        if (classNames.isEmpty()) {
            attributes().remove("class")
        } else {
            attributes().put("class", classNames.joinToString(" "))
        }
        return this
    }

    /**
     * Tests if this element has a class. Case-insensitive.
     * @param className name of class to check for
     * @return true if it does, false if not
     */
    // performance sensitive
    fun hasClass(className: String): Boolean {
        if (attributes == null) return false
        val classAttr: String = attributes!!.getIgnoreCase("class")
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

    /**
     * Add a class name to this element's `class` attribute.
     * @param className class name to add
     * @return this element
     */
    fun addClass(className: String): Element {
        val classes = classNames()
        classes.add(className)
        classNames(classes)
        return this
    }

    override fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings) {
        val tagName = safeTagName(out.syntax())
        accum.append('<').append(tagName)
        attributes?.html(accum, out)

        if (serializationTarget().childNodes.isEmpty()) {
            val xmlMode = out.syntax() == Document.OutputSettings.Syntax.xml || tag.namespace() != Parser.NamespaceHtml
            if (xmlMode && (tag.`is`(Tag.SeenSelfClose) || (tag.isKnownTag() && (tag.isEmpty() || tag.isSelfClosing())))) {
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

    override fun outerHtmlTail(accum: QuietAppendable, out: Document.OutputSettings) {
        if (serializationTarget().childNodes.isNotEmpty())
            accum.append("</").append(safeTagName(out.syntax())).append('>')
        // if empty, we have already closed in htmlHead
    }

    /* If XML syntax, normalizes < to _ in tag name. */
    private fun safeTagName(syntax: Document.OutputSettings.Syntax): String? {
        return if (syntax == Document.OutputSettings.Syntax.xml) Normalizer.xmlSafeTagName(tagName()) else tagName()
    }

    /**
     * Retrieves the element's inner HTML. E.g. on a `<div>` with one empty `<p>`, would return
     * `<p></p>`. (Whereas [.outerHtml] would return `<div><p></p></div>`.)
     *
     * @return String of HTML.
     * @see .outerHtml
     */
    fun html(): String {
        val sb = StringUtil.borrowBuilder()
        html(sb)
        val html = StringUtil.releaseBuilder(sb)
        return if (outputSettings(this).prettyPrint()) html.trim { it <= ' ' } else html
    }

    override fun <T : Appendable> html(appendable: T): T {
        var child = serializationTarget().firstChild()
        if (child != null) {
            val printer = Printer.printerFor(child, QuietAppendable.wrap(appendable))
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
            childNodes[i]._siblingIndex = i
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
                if (el.attributes?.hasKey(key) == true) return el.attributes!![key]
                el = el.parent()
            }
            return null
        }

        private fun <E : Element?> indexInList(search: Element, elements: List<E>): Int {
            val size = elements.size
            for (i in 0 until size) {
                if (elements[i] === search) return i
            }
            return 0
        }

        private fun wholeTextOf(nodeStream: Sequence<Node>): String {
            return nodeStream.map { node ->
                when {
                    node is TextNode -> node.getWholeText()
                    node.nameIs("br") -> "\n"
                    else -> ""
                }
            }.joinToString("")
        }

        private fun appendNormalisedText(
            accum: StringBuilder,
            textNode: TextNode,
        ) {
            val text: String = textNode.getWholeText()
            if (preserveWhitespace(textNode._parentNode) || textNode is CDataNode) {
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
            // looks only at this element and five levels up, to prevent recursion & needless stack searches
            if (node is Element) {
                var el = node as Element?
                var i = 0
                do {
                    if (el!!.tag.preserveWhitespace()) return true
                    el = el.parent()
                    i++
                } while (i < 6 && el != null)
            }
            return false
        }
    }
}
