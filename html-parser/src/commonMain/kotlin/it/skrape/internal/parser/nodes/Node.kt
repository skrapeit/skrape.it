package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.helper.Validate
import it.skrape.internal.parser.util.QuietAppendable
import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.util.StringUtil.borrowBuilder
import it.skrape.internal.parser.util.StringUtil.releaseBuilder
import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.select.NodeVisitor

import kotlin.reflect.KClass

/**
The base, abstract Node model. {@link Element}, {@link Document}, {@link Comment}, {@link TextNode}, et al.,
are instances of Node.
 */

internal abstract class Node protected constructor() {
    var _parentNode: Element? = null // Nodes don't always have parents
    var _siblingIndex: Int = 0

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
        return _parentNode != null && _parentNode!!.normalName() == normalName
    }

    /**
     * Check if this Node has an actual Attributes object.
     */
    abstract fun hasAttributes(): Boolean

    /**
     * Checks if this node has a parent. Nodes won't have parents if (e.g.) they are newly created and not added as a child
     * to an existing node, or if they are a [.shallowClone]. In such cases, [.parent] will return `null`.
     * @return if this node has a parent.
     */
    fun hasParent(): Boolean {
        return _parentNode != null
    }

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
        if (!hasAttributes()) return Node.EmptyString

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
     * Get the number of attributes that this Node has.
     * @return the number of attributes
     */
    fun attributesSize(): Int {
        // added so that we can test how many attributes exist without implicitly creating the Attributes object
        return if (hasAttributes()) attributes().size() else 0
    }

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
        val attributeKey = settings.normalizeAttribute(attributeKey)
        attributes().putIgnoreCase(attributeKey, attributeValue)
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
        Validate.notEmpty(attributeKey)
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

    /**
     * Get this node's children. Presented as an unmodifiable list: new children can not be added, but the child nodes
     * themselves can be manipulated.
     * @return list of children. If no children, returns an empty list.
     */
    fun childNodes(): List<Node> {
        if (childNodeSize() == 0) return EmptyNodes
        val children: List<Node> = ensureChildNodes()
        // wrapped so that looping and moving will not throw a CME as the source changes
        val rewrap: MutableList<Node> = ArrayList<Node>(children.size)
        rewrap.addAll(children)
        return rewrap // TODO: unmodified list
    }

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
     * @see #hasParent()
     * @see #parentElement();
     */
    open fun parent(): Node? = _parentNode

    /**
     * Gets this node's parent node. Not overridable by extending classes, so useful if you really just need the Node type.
     * @return parent node; or null if no parent.
     */
    fun parentNode(): Node? = _parentNode

    /**
     * Get this node's root node; that is, its topmost ancestor. If this node is the top ancestor, returns `this`.
     * @return topmost ancestor.
     */
    open fun root(): Node {
        var node: Node = this
        while (node._parentNode != null) node = node._parentNode!!
        return node
    }

    /**
     * Gets the Document associated with this Node.
     * @return the Document associated with this Node, or null if there is no such Document.
     */
    fun ownerDocument(): Document? {
        var node: Node? = this
        while (node != null) {
            if (node is Document) return node
            node = node._parentNode
        }
        return null
    }

    /**
     * Remove (delete) this node from the DOM tree. If this node has children, they are also removed. If this node is
     * an orphan, nothing happens.
     */
    fun remove() {
        if (_parentNode != null) _parentNode!!.removeChild(this)
    }

    /**
     * Insert the specified node into the DOM before this node (as a preceding sibling).
     * @param node to add before this node
     * @return this node, for chaining
     * @see .after
     */
    open fun before(node: Node): Node {
        // if the incoming node is a sibling of this, remove it first so siblingIndex is correct on add
        if (node.parentNode() === parentNode()) node.remove()

        parentNode()?.addChildren(siblingIndex(), node)
        return this
    }

    /**
     * Replace this node in the DOM with the supplied node.
     * @param inNode the node that will replace the existing node.
     */
    fun replaceWith(inNode: Node) {
        if (_parentNode == null) _parentNode = inNode._parentNode; // allows old to have been temp removed before replacing
        _parentNode!!.replaceChild(this, inNode)
    }

    protected fun setParentNode(parentNode: Node) {
        if (this._parentNode != null) this._parentNode!!.removeChild(this)
        this._parentNode = parentNode as Element
    }

    fun replaceChild(out: Node, inNode: Node) {
        Validate.isTrue(out._parentNode === this)
        if (out === inNode) return // no-op self replacement
        if (inNode._parentNode != null) inNode._parentNode!!.removeChild(inNode)
        val index = out.siblingIndex()
        ensureChildNodes()[index] = inNode
        inNode._parentNode = this as Element
        inNode._siblingIndex = index
        out._parentNode = null
    }

    protected open fun removeChild(out: Node) {
        Validate.isTrue(out._parentNode === this)
        val el: Element = this as Element
        if (el.hasValidChildren())  // can remove by index
            ensureChildNodes().removeAt(out._siblingIndex)
        else ensureChildNodes().remove(out) // iterates, but potentially not every one

        el.invalidateChildren()
        out._parentNode = null
    }

    fun addChildren(vararg children: Node) {
        // most used. short circuit addChildren(int), which hits reindex children and array copy
        val nodes = ensureChildNodes()
        for (child in children) {
            reparentChild(child)
            nodes.add(child)
            child._siblingIndex = nodes.size - 1
        }
    }

    fun addChildren(index: Int, vararg children: Node) {
        // todo clean up all these and use the list, not the var array. just need to be careful when iterating the incoming (as we are removing as we go)
        if (children.isEmpty()) {
            return
        }
        val nodes = ensureChildNodes()

        // fast path - if used as a wrap (index=0, children = child[0].parent.children - do inplace
        val firstParent = children[0].parent()
        if (firstParent != null && firstParent.childNodeSize() == children.size) {
            var sameList = true
            val firstParentNodes: List<Node> = firstParent.ensureChildNodes()
            // identity check contents to see if same
            var i = children.size
            while (i-- > 0) {
                if (children[i] != firstParentNodes[i]) {
                    sameList = false
                    break
                }
            }
            if (sameList) { // moving, so OK to empty firstParent and short-circuit
                firstParent.empty()
                nodes.addAll(index, listOf(*children))
                i = children.size
                while (i-- > 0) {
                    children[i]._parentNode = this as Element
                }
                (this as Element).invalidateChildren()
                return
            }
        }
        for (child in children) {
            reparentChild(child)
        }
        nodes.addAll(index, listOf(*children))
        (this as Element).invalidateChildren()
    }

    protected fun reparentChild(child: Node) {
        child.setParentNode(this)
    }

    /**
     * Retrieves this node's sibling nodes. Similar to [node.parent.childNodes()][.childNodes], but does not
     * include this node (a node is not a sibling of itself).
     * @return node siblings. If the node has no parent, returns an empty list.
     */
    fun siblingNodes(): List<Node> {
        if (_parentNode == null) return emptyList()
        val nodes: List<Node> = _parentNode!!.ensureChildNodes()
        val siblings: MutableList<Node> = ArrayList<Node>(nodes.size - 1)
        for (node in nodes) if (node != this) siblings.add(node)
        return siblings
    }

    /**
     * Get this node's next sibling.
     * @return next sibling, or {@code null} if this is the last sibling
     */
    fun nextSibling(): Node? {
        val parent = _parentNode ?: return null
        val index = siblingIndex() + 1
        return if (index < parent.childNodeSize()) parent.childNode(index) else null
    }

    /**
     * Get this node's previous sibling.
     * @return the previous sibling, or @{code null} if this is the first sibling
     */
    fun previousSibling(): Node? {
        val parent = _parentNode ?: return null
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
        if (_parentNode != null && !_parentNode!!.hasValidChildren()) _parentNode!!.reindexChildren()
        return _siblingIndex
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
        return if (_parentNode != null) {
            _parentNode!!.firstChild()
        } else this // orphan is its own first sibling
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
    open fun nextElementSibling(): Element? {
        var next: Node? = this
        while ((next?.nextSibling().also { next = it }) != null) {
            if (next is Element) return next
        }
        return null
    }

    /**
     * Gets the previous Element sibling of this node.
     *
     * @return the previous element, or null if there is no previous element
     * @see .nextElementSibling
     */
    open fun previousElementSibling(): Element? {
        var prev: Node? = this
        while ((prev?.previousSibling().also { prev = it }) != null) {
            if (prev is Element) return prev
        }
        return null
    }

    /**
     * Perform a depth-first traversal through this node and its descendants.
     * @param nodeVisitor the visitor callbacks to perform on each node
     * @return this node, for chaining
     */
    open fun traverse(nodeVisitor: NodeVisitor): Node {
        nodeVisitor.traverse(this)
        return this
    }

    /**
     * Returns a Stream of this Node and all of its descendant Nodes. The stream has document order.
     * @return a stream of all nodes.
     * @see Element.stream
     */
    fun nodeStream(): Sequence<Node> {
        return NodeUtils.stream(this, Node::class)
    }

    /**
     * Returns a Stream of this and descendant nodes, containing only nodes of the specified type. The stream has document
     * order.
     * @return a stream of nodes filtered by type.
     * @see Element.stream
     */

    fun <T : Node> nodeStream(type: KClass<T>): Sequence<T> {
        return NodeUtils.stream(this, type)
    }

    /**
     * Get the outer HTML of this node. For example, on a `p` element, may return `<p>Para</p>`.
     * @return outer HTML
     * @see Element.html
     * @see Element.text
     */
    open fun outerHtml(): String {
        val sb = borrowBuilder()
        outerHtml(QuietAppendable.wrap(sb))
        return releaseBuilder(sb)
    }

    fun outerHtml(accum: Appendable) {
        outerHtml(QuietAppendable.wrap(accum))
    }

    fun outerHtml(accum: QuietAppendable) {
        val printer = Printer.printerFor(this, accum)
        printer.traverse(this)
    }

    /**
     * Get the outer HTML of this node.
     * @param accum accumulator to place HTML into
     */
    internal abstract fun outerHtmlHead(accum: QuietAppendable, out: Document.OutputSettings)

    internal abstract fun outerHtmlTail(accum: QuietAppendable, out: Document.OutputSettings)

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
        val EmptyNodes: MutableList<Node> = mutableListOf()
        const val EmptyString: String = ""
    }
}
