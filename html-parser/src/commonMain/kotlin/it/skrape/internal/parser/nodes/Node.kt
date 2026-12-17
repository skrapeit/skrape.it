package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.select.NodeVisitor


/**
The base, abstract Node model. {@link Element}, {@link Document}, {@link Comment}, {@link TextNode}, et al.,
are instances of Node.
 */

internal abstract class Node protected constructor() {
    var parentRef: Element? = null // Nodes don't always have parents
    var indexInParent: Int = 0

    /**
     * Get the node name of this node. Use for debugging purposes and not logic switching (for that, use instanceof).
     * @return node name
     */
    abstract fun nodeName(): String

    /**
     * Get the normalized name of this node. For node types other than Element, this is the same as [.nodeName].
     * For an Element, will be the lower-cased tag name.
     * @return normalized node name
     */
    open fun normalName(): String {
        return nodeName()
    }

    /**
     * Get the node's value. For a TextNode, the whole text; for a Comment, the comment data; for an Element,
     * wholeOwnText. Returns "" if there is no value.
     * @return the node's value
     */
    open fun nodeValue(): String {
        return ""
    }

    /**
     * Test if this node has the specified normalized name, in any namespace.
     * @param normalName a normalized element name (e.g. `div`).
     * @return true if the element's normal name matches exactly
     */
    fun nameIs(normalName: String?): Boolean {
        return normalName() == normalName
    }

    /**
     * Test if this node's parent has the specified normalized name.
     * @param normalName a normalized name (e.g. `div`).
     * @return true if the parent element's normal name matches exactly
     */
    fun parentNameIs(normalName: String): Boolean {
        return parentRef?.nameIs(normalName) == true
    }

    /**
     * Check if this Node has an actual Attributes object.
     */
    abstract fun hasAttributes(): Boolean

    /**
     * Get an attribute's value by its key. **Case insensitive**
     *
     *
     * To get an absolute URL from an attribute that may be a relative URL, prefix the key with `**abs:**`,
     * which is a shortcut to the [.absUrl] method.
     *
     * E.g.:
     * <blockquote>`String url = a.attr("abs:href");`</blockquote>
     *
     * @param attributeKey The attribute key.
     * @return The attribute, or empty string if not present (to avoid nulls).
     * @see .attributes
     * @see .hasAttr
     * @see .absUrl
     */
    open fun attr(attributeKey: String): String {
        if (!hasAttributes()) return EMPTY_STRING

        val value = attributes().getIgnoreCase(attributeKey)
        return if (value.isNotEmpty()) {
            value
        } else if (attributeKey.startsWith("abs:")) {
            absUrl(attributeKey.substring("abs:".length))
        } else {
            ""
        }
    }

    /**
     * Get each of the Element's attributes.
     * @return attributes (which implements Iterable, with the same order as presented in the original HTML).
     */
    abstract fun attributes(): Attributes

    /**
     * Set an attribute (key=value). If the attribute already exists, it is replaced. The attribute key comparison is
     * **case insensitive**. The key will be set with case sensitivity as set in the parser settings.
     * @param attributeKey The attribute key.
     * @param attributeValue The attribute value.
     * @return this (for chaining)
     */
    open fun attr(attributeKey: String, attributeValue: String?): Node {
        val doc = ownerDocument()
        val settings = doc?.parser()?.settings() ?: ParseSettings.htmlDefault
        val key = settings.normalizeAttribute(attributeKey)
        attributes().putIgnoreCase(key, attributeValue)
        return this
    }

    /**
     * Test if this Node has an attribute. **Case insensitive**.
     * @param attributeKey The attribute key to check.
     * @return true if the attribute exists, false if not.
     */
    open fun hasAttr(attributeKey: String): Boolean {
        if (!hasAttributes()) return false
        if (attributeKey.startsWith("abs:")) {
            val key = attributeKey.substring("abs:".length)
            if (attributes().hasKeyIgnoreCase(key) && absUrl(key).isNotEmpty()) return true
        }
        return attributes().hasKeyIgnoreCase(attributeKey)
    }

    /**
     * Get the base URI that applies to this node. Will return an empty string if not defined. Used to make relative links
     * absolute.
     *
     * @return base URI
     * @see .absUrl
     */
    abstract fun baseUri(): String

    /**
     * Set the baseUri for just this node (not its descendants), if this Node tracks base URIs.
     * @param baseUri new URI
     */
    protected abstract fun doSetBaseUri(baseUri: String?)

    /**
     * Update the base URI of this node and all of its descendants.
     * @param baseUri base URI to set
     */
    fun setBaseUri(baseUri: String) {
        doSetBaseUri(baseUri)
    }

    /**
     * Get an absolute URL from a URL attribute that may be relative (such as an `<a href>` or
     * `<img src>`).
     *
     *
     * E.g.: `String absUrl = linkEl.absUrl("href");`
     *
     *
     *
     * If the attribute value is already absolute (i.e. it starts with a protocol, like
     * `http://` or `https://` etc), and it successfully parses as a URL, the attribute is
     * returned directly. Otherwise, it is treated as a URL relative to the element's [.baseUri], and made
     * absolute using that.
     *
     *
     *
     * As an alternate, you can use the [.attr] method with the `abs:` prefix, e.g.:
     * `String absUrl = linkEl.attr("abs:href");`
     *
     *
     * @param attributeKey The attribute key
     * @return An absolute URL if one could be made, or an empty string (not null) if the attribute was missing or
     * could not be made successfully into a URL.
     * @see .attr
     *
     */
    open fun absUrl(attributeKey: String): String {
        require(attributeKey.isNotEmpty()) { "Empty attribute key" }
        return if (!(hasAttributes() && attributes().hasKeyIgnoreCase(attributeKey))) {
            ""
        } else {
            StringUtil.resolve(
                baseUri(),
                attributes().getIgnoreCase(attributeKey),
            )
        }
    }

    protected abstract fun ensureChildNodes(): MutableList<Node>

    /**
     * Get a child node by its 0-based index.
     * @param index index of child node
     * @return the child node at this index.
     * @throws IndexOutOfBoundsException if the index is out of bounds.
     */
    open fun childNode(index: Int): Node {
        return ensureChildNodes()[index]
    }

    /** Snapshot so tree construction can reparent children during iteration. */
    fun childNodes(): List<Node> = List(childNodeSize(), ::childNode)

    /**
     * Get the number of child nodes that this node holds.
     * @return the number of child nodes that this node holds.
     */
    abstract fun childNodeSize(): Int

    /**
     * Delete all this node's children.
     * @return this node, for chaining
     */
    abstract fun empty(): Node?

    /**
     * Gets this node's parent node. This is always an Element.
     * @return parent node; or null if no parent.
     */
    open fun parent(): Node? = parentRef

    /**
     * Gets this node's parent node. Not overridable by extending classes, so useful if you really just need the Node type.
     * @return parent node; or null if no parent.
     */
    fun parentNode(): Node? = parentRef

    /**
     * Get this node's root node; that is, its topmost ancestor. If this node is the top ancestor, returns `this`.
     * @return topmost ancestor.
     */
    open fun root(): Node {
        var node: Node = this
        while (true) node = node.parentRef ?: return node
    }

    /**
     * Gets the Document associated with this Node.
     * @return the Document associated with this Node, or null if there is no such Document.
     */
    fun ownerDocument(): Document? {
        var node: Node? = this
        while (node != null) {
            if (node is Document) return node
            node = node.parentRef
        }
        return null
    }

    /**
     * Remove (delete) this node from the DOM tree. If this node has children, they are also removed. If this node is
     * an orphan, nothing happens.
     */
    fun remove() {
        parentRef?.removeChild(this)
    }

    /**
     * Insert the specified node into the DOM before this node (as a preceding sibling).
     * @param node to add before this node
     * @return this node, for chaining
     * @see .after
     */
    fun before(node: Node) {
        val parent = parentRef ?: return
        if (node === this) return
        node.remove()
        parent.ensureChildNodes().add(siblingIndex(), node)
        node.parentRef = parent
        parent.invalidateChildren()
    }

    fun replaceWith(inNode: Node) {
        checkNotNull(parentRef).replaceChild(this, inNode)
    }

    fun replaceChild(out: Node, inNode: Node) {
        require(out.parentRef === this)
        if (out === inNode) return // no-op self replacement
        inNode.remove()
        val index = out.siblingIndex()
        ensureChildNodes()[index] = inNode
        inNode.parentRef = this
        inNode.indexInParent = index
        out.parentRef = null
    }

    protected open fun removeChild(out: Node) {
        require(out.parentRef === this)
        if (hasValidChildren()) ensureChildNodes().removeAt(out.indexInParent)
        else ensureChildNodes().remove(out)
        invalidateChildren()
        out.parentRef = null
    }

    /**
     * Get this node's next sibling.
     * @return next sibling, or {@code null} if this is the last sibling
     */
    fun nextSibling(): Node? {
        val parent = parentRef ?: return null
        val index = siblingIndex() + 1
        return if (index < parent.childNodeSize()) parent.childNode(index) else null
    }

    /**
     * Get this node's previous sibling.
     * @return the previous sibling, or @{code null} if this is the first sibling
     */
    fun previousSibling(): Node? {
        val parent = parentRef ?: return null
        val index = siblingIndex() - 1
        return if (index >= 0) parent.childNode(index) else null
    }

    /**
     * Get the list index of this node in its node sibling list. E.g. if this is the first node
     * sibling, returns 0.
     * @return position in node sibling list
     * @see it.skrape.internal.parser.nodes.Element.elementSiblingIndex
     */
    fun siblingIndex(): Int {
        val parent = parentRef
        if (parent != null && !parent.hasValidChildren()) parent.reindexChildren()
        return indexInParent
    }

    /**
     * Gets the first child node of this node, or `null` if there is none. This could be any Node type, such as an
     * Element, TextNode, Comment, etc. Use [Element.firstElementChild] to get the first Element child.
     * @return the first child node, or null if there are no children.
     * @see Element.firstElementChild
     * @see .lastChild
     */
    fun firstChild(): Node? {
        return if (childNodeSize() == 0) null else childNode(0)
    }

    /**
     * Gets the first sibling of this node. That may be this node.
     *
     * @return the first sibling node
     */
    fun firstSibling(): Node? {
        return parentRef?.firstChild() ?: this
    }

    /**
     * Gets the next sibling Element of this node. E.g., if a `div` contains two `p`s, the
     * `nextElementSibling` of the first `p` is the second `p`.
     *
     * This is similar to [.nextSibling], but specifically finds only Elements.
     *
     * @return the next element, or null if there is no next element
     * @see .previousElementSibling
     */
    fun nextElementSibling(): Element? {
        var next = nextSibling()
        while (next != null && next !is Element) next = next.nextSibling()
        return next
    }

    fun previousElementSibling(): Element? {
        var previous = previousSibling()
        while (previous != null && previous !is Element) previous = previous.previousSibling()
        return previous
    }

    fun traverse(visitor: NodeVisitor) = visitor.traverse(this)

    /** Lazy pre-order traversal. Stop at this root even when it has siblings. */
    fun nodeStream(): Sequence<Node> = generateSequence(this) { node ->
        node.firstChild() ?: node.nextAfterSubtree(this)
    }

    private fun nextAfterSubtree(root: Node): Node? {
        var node: Node? = this
        while (node != null && node !== root) {
            node.nextSibling()?.let { return it }
            node = node.parentRef
        }
        return null
    }

    open val outputSettings: Document.OutputSettings
        get() = ownerDocument()?.outputSettings ?: Document.OutputSettings.HTML

    /**
     * Get the outer HTML of this node. For example, on a `p` element, may return `<p>Para</p>`.
     * @return outer HTML
     * @see Element.html
     * @see Element.text
     */
    open fun outerHtml(): String = buildString { outerHtml(this) }

    fun outerHtml(accum: Appendable) {
        Printer.printerFor(this, accum).traverse(this)
    }

    /**
     * Get the outer HTML of this node.
     * @param accum accumulator to place HTML into
     */
    internal abstract fun outerHtmlHead(accum: Appendable, out: Document.OutputSettings)

    internal abstract fun outerHtmlTail(accum: Appendable, out: Document.OutputSettings)

    /**
     * Write this node and its children to the given [Appendable].
     *
     * @param appendable the [Appendable] to write to.
     * @return the supplied [Appendable], for chaining.
     */

    open fun <T : Appendable> html(appendable: T): T {
        outerHtml(appendable)
        return appendable
    }

    /**
     * Gets this node's outer HTML.
     * @return outer HTML.
     * @see .outerHtml
     */
    override fun toString(): String {
        return outerHtml()
    }

    companion object {
        const val EMPTY_STRING: String = ""
    }
}
