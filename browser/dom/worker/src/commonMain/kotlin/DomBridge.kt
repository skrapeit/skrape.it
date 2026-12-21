package it.skrape.script.host

import it.skrape.browser.protocol.Destination
import it.skrape.browser.protocol.ResourceRequest
import it.skrape.browser.protocol.WorkerWire
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.Tag
import it.skrape.internal.parser.select.Evaluator
import it.skrape.internal.parser.select.QueryParser

/** Handles are local to one document. Moving a node must preserve its JS identity. */
internal class DomBridge(
    private val policy: PagePolicy? = null,
    private val budget: PageBudget = PageBudget(),
) {
    private val handles = HashMap<Node, String>()
    private val nodes = mutableListOf<Node>()
    private val paths = mutableMapOf<String, DescendantPath>()
    private val selectors = mutableMapOf<String, Evaluator>()
    private var ids: DocumentIds? = null
    private var baseHref: String? = null
    private val sheets = mutableMapOf<Element, String>()
    private var styles: DocumentStyles? = null

    private fun styles() = styles ?: DocumentStyles(nodes.first() as Document, sheets, policy).also { styles = it }

    fun layout(document: Document, preview: Preview?): String {
        attach(document)
        return styles().layout(document, preview, ShadowDeclarations())
    }

    private val fetched = mutableMapOf<Triple<Int, String, ResourceRequest>, String?>()
    private var policyVersion = 0

    fun beforePolicyChange(meta: Element) {
        policyVersion++
        meta.ownerDocument()?.stream()?.forEach { element ->
            if (element.normalName() == "style") policy?.preserveStyle(element)
        }
    }

    // Browser mode checks a stylesheet as the parser reaches it. Legacy previews
    // use the same bounded loader after parsing and skip already loaded sheets.
    fun loadStylesheet(link: Element, load: (String, ResourceRequest) -> String?) {
        if (link in sheets || link.hasAttr("disabled")) return
        if (!Viewport.matches(link.attr("media"))) return
        val rel = link.attr("rel").lowercase().split(Regex("""\s+"""))
        if ("stylesheet" !in rel || "alternate" in rel) return
        val href = link.attr("href").trim()
        if (href.isEmpty() || href.length > WorkerWire.URL_BYTES) return
        val url = try {
            resolveUrl(link.baseUri, href).substringBefore('#')
        } catch (_: IllegalArgumentException) {
            return
        }
        if (url.length > WorkerWire.URL_BYTES || !url.startsWith("http://") && !url.startsWith("https://")) return
        val request = link.resourceRequest(Destination.STYLE)
        val key = Triple(policyVersion, url, request)
        if (key !in fetched && fetched.size < 16) fetched[key] = load(url, request)
        sheets[link] = fetched[key] ?: return
        styles?.invalidate()
    }

    inline fun stylesheet(id: Int, load: (Element) -> String?): Boolean {
        val link = nodes[id] as Element
        require(link.normalName() == "link")
        styles?.invalidate()
        sheets.remove(link)
        sheets[link] = load(link) ?: return false
        return true
    }

    fun invalidateTree() {
        ids = null
        baseHref = null
        styles?.invalidate()
    }

    fun attach(document: Document) {
        if (nodes.isEmpty()) ref(document)
        require(nodes.first() === document) { "A page cannot change document" }
    }

    fun clear() {
        nodes.clear()
        handles.clear()
        selectors.clear()
        paths.clear()
        sheets.clear()
        fetched.clear()
        styles = null
        invalidateTree()
    }

    fun script(id: Int): Element = (nodes[id] as Element).also { require(it.normalName() == "script") }

    fun scriptId(element: Element): String = ref(element).removePrefix("s")

    fun ref(node: Node?): String {
        if (node == null) return "-1"
        return handles.getOrPut(node) {
            require(nodes.size < 100_000) { "Node handle limit" }
            nodes.add(node)
            val id = nodes.lastIndex.toString()
            // A typed handle avoids a tag lookup on every node in the JS adapter.
            when {
                node !is Element -> id
                node.tag.namespace == Parser.NAMESPACE_SVG -> "s$id"
                node.elementIs("canvas", Parser.NAMESPACE_HTML) -> "v$id"
                else -> id
            }
        }
    }

    private fun typed(node: Node?): String = when (node) {
        null, is Element -> ref(node)
        is Comment -> "c" + ref(node)
        is DocumentType -> "d" + ref(node)
        else -> "t" + ref(node)
    }

    // NodeFilter bits follow the same node types as typed handles. Skipped nodes need no JS wrappers.
    private fun Node.nextMatching(root: Node, whatToShow: Int): Node? {
        var next = nextInTree(root)
        while (next != null) {
            val mask = when (next) {
                is Element -> 1
                is Comment -> 0x80
                is DocumentType -> 0x200
                else -> 4 // Text, including raw script and style data.
            }
            if (whatToShow and mask != 0) return next
            next = next.nextInTree(root)
        }
        return null
    }

    private inline fun <T> query(css: String, run: (Evaluator) -> T): T {
        require(css.length <= 8192) { "Selector length limit" }
        val evaluator = selectors[css] ?: QueryParser.parse(css).also {
            if (selectors.size < 128 && css.length <= 512) selectors[css] = it
        }
        try {
            return run(evaluator)
        } finally {
            evaluator.reset()
        }
    }

    private fun Element.treeRoot(): Element {
        var top = this
        while (true) top = top.parentRef ?: return top
    }

    private fun closest(element: Element, css: String, selfOnly: Boolean): Element? = query(css) { evaluator ->
        val root = element.treeRoot()
        var candidate: Element? = element
        while (candidate != null && candidate !is Document) {
            if (evaluator.matches(root, candidate)) return@query candidate
            if (selfOnly) break
            candidate = candidate.parent()
        }
        null
    }

    private fun select(root: Element, css: String, first: Boolean): String = query(css) { evaluator ->
        if (first && evaluator is Evaluator.Id) return@query ref(root.byId(evaluator.id))
        val matches = root.stream().filter { it !== root && evaluator.matches(root, it) }
        if (first) ref(matches.firstOrNull()) else matches.joinToString(",", transform = ::ref)
    }

    private fun Element.byId(id: String): Element? {
        if (id.isEmpty()) return null
        if (this !== nodes.first()) return stream().firstOrNull { it !== this && it.id() == id }
        val index = ids ?: DocumentIds(this).also { ids = it }
        return index.find(id)
    }

    private fun Node.isWithin(root: Node): Boolean {
        var node: Node? = this
        while (node != null) {
            if (node === root) return true
            node = node.parentRef
        }
        return false
    }

    private fun insert(parent: Element, child: Node, before: Node? = null) {
        require(before == null || before.parent() === parent) { "Not a child" }
        require(child !is Document && child !is DocumentType)
        require(!parent.isWithin(child)) { "DOM cycle" }
        if (child === before) return
        invalidateTree()
        if (before == null) parent.appendChild(child) else before.before(child)
    }

    private fun replace(parent: Element, child: Node, old: Node, fragment: Boolean): String {
        if (old.parentRef !== parent) return "NotFoundError"
        if (old === child) return ""
        if (child is Document || child is DocumentType || parent.isWithin(child)) return "HierarchyRequestError"

        val added = if (fragment) {
            require(child is Element)
            // Charge the same per-node work before moving any children.
            repeat(child.childNodeSize()) { budget.call() }
            child.childNodes().also { child.empty() }
        } else {
            // Moving an earlier sibling changes the index of the node being replaced.
            child.remove()
            listOf(child)
        }
        parent.ensureChildNodes().replaceAt(old.siblingIndex(), added)
        old.parentRef = null
        added.forEach { it.parentRef = parent }
        invalidateTree()
        return ""
    }

    private fun adjacent(element: Element, position: String, html: String): List<Node> {
        val outside = position == "beforebegin" || position == "afterend"
        val parent = if (outside) requireNotNull(element.parent()) else element
        val before = when (position) {
            "beforebegin" -> element
            "afterend" -> element.nextSibling()
            "afterbegin" -> parent.firstChild()
            "beforeend" -> null
            else -> error("Invalid insertion position")
        }
        val added = parent.fragment(html)
        for (node in added) insert(parent, node, before)
        return added
    }

    // Detach the list before reparenting nodes changes the fragment's children.
    private fun Element.fragment(html: String): List<Node> =
        Parser(HtmlTreeBuilder()).apply { scriptingEnabled = true }.parseFragmentInput(html, this, baseUri).toList()

    private fun replaceHtml(element: Element, html: String) {
        val children = element.fragment(html)
        val target = element.insertionTarget()
        invalidateTree()
        target.empty()
        for (node in children) target.appendChild(node)
    }

    private fun createElement(tag: String, url: String, namespace: String = Parser.NAMESPACE_HTML): Element =
        if (namespace == Parser.NAMESPACE_HTML && tag.equals("template", ignoreCase = true)) {
            TemplateElement(Tag.valueOf("template", Parser.NAMESPACE_HTML), Attributes(), url)
        } else {
            Element(tag.lowercase(), namespace)
        }

    private fun Element.cloneNode(deep: Boolean, url: String): Element {
        val target = copyElement(url)
        if (deep) copyChildrenTo(target, Element::insertionTarget) { child ->
            // The subtree crosses the bridge once. Charge for its contents before copying each node.
            budget.call()
            when (child) {
                is Element -> child.copyElement(url)
                is DocumentType -> null
                else -> {
                    val text = child.nodeValue()
                    budget.charge(text.length)
                    if (child is Comment) Comment(text) else TextNode(text)
                }
            }
        }
        return target
    }

    private fun Element.copyElement(url: String): Element {
        val copy = if (this is TemplateContent) Element("div") else createElement(normalName(), url, tag.namespace)
        // The script-visible iterator omits parser metadata such as the base URL.
        attributes?.forEach { attr ->
            budget.call()
            budget.charge(attr.key.length + attr.value.length)
            copy.attributes().add(attr.key, attr.value)
        }
        return copy
    }

    // Align depths, then compare the first distinct children below the common ancestor.
    // Keep this walk on the host so sorting a list needs one bridge call per comparison.
    private fun Node.positionRelativeTo(other: Node): Int {
        if (this === other) return 0
        if (parentRef != null && parentRef === other.parentRef) return siblingOrder(other)
        var left = this
        var right = other
        val delta = depth() - other.depth()
        if (delta > 0) {
            repeat(delta) { left = checkNotNull(left.parentRef) }
        } else {
            repeat(-delta) { right = checkNotNull(right.parentRef) }
        }
        if (left === right) return if (delta > 0) PRECEDING or CONTAINS else FOLLOWING or CONTAINED_BY

        while (left.parentRef !== right.parentRef) {
            left = checkNotNull(left.parentRef)
            right = checkNotNull(right.parentRef)
        }
        if (left.parentRef != null) return left.siblingOrder(right)
        // Different trees have no document order. Order their roots consistently for this realm.
        val order = if (ref(left) < ref(right)) FOLLOWING else PRECEDING
        return DISCONNECTED or IMPLEMENTATION_SPECIFIC or order
    }

    private fun Node.siblingOrder(other: Node) = if (siblingIndex() < other.siblingIndex()) FOLLOWING else PRECEDING

    private fun Node.depth(): Int {
        var depth = 0
        var current = parentRef
        while (current != null) {
            depth++
            current = current.parentRef
        }
        return depth
    }

    private companion object {
        const val DISCONNECTED = 1
        const val PRECEDING = 2
        const val FOLLOWING = 4
        const val CONTAINS = 8
        const val CONTAINED_BY = 16
        const val IMPLEMENTATION_SPECIFIC = 32
    }

    fun apply(op: String, id: Int, key: String, value: String, url: String): String {
        val node = nodes[id]
        when (op) {
            "create" -> return ref(createElement(key, url))
            "createNS" -> return ref(createElement(key, url, value))
            "clone" -> return ref((node as Element).cloneNode(key == "deep", url))
            "template" -> return ref((node as TemplateElement).content)
            "newText" -> return ref(TextNode(key))
            "newComment" -> return ref(Comment(key))
            "parseDoc" -> return ref(if (value == "text/html") Parser.parse(key, url) else Parser.xmlParser().parseInput(key, url))
            "newDoc" -> return ref(Parser.parse("<!doctype html><html><head></head><body></body></html>", url))
            "equal" -> return if (node.sameSubtree(nodes[key.toInt()], childrenOnly = value == "children")) "1" else "0"
            "position" -> return node.positionRelativeTo(nodes[key.toInt()]).toString()
            "treeRoot" -> return typed(node.parentRef?.treeRoot() ?: node)
            "contains" -> return if (nodes[key.toInt()].isWithin(node)) "1" else "0"
            "parent" -> return ref(node.parent())
            "previous" -> return typed(node.previousSibling())
            "next" -> return typed(node.nextSibling())
            "previousElement" -> return ref(node.previousElementSibling())
            "nextElement" -> return ref(node.nextElementSibling())
            "walk" -> return typed(node.nextMatching(nodes[key.toInt()], value.toInt()))
            "firstNode" -> return typed(node.firstChild())
            "lastNode" -> return typed(if (node.childNodeSize() == 0) null else node.childNode(node.childNodeSize() - 1))
            "childNodes" -> return node.childNodes().joinToString(",", transform = ::typed)
            "data" -> return node.nodeValue()
            "setData" -> {
                require(node is TextNode || node is DataNode || node is Comment)
                node.parentRef?.let { if (it.normalName() == "style") styles?.styleTextChanged(it) }
                node.coreValue(key)
                return ""
            }
            "remove" -> {
                invalidateTree()
                node.remove()
                return ""
            }
            else -> return elementOperation(node as Element, op, key, value, url)
        }
    }

    private fun elementOperation(el: Element, op: String, key: String, value: String, url: String): String {
        when (op) {
            "base" -> return baseHref ?: (nodes.first() as Document).stream()
                .firstOrNull { it.normalName() == "base" && it.hasAttr("href") }
                ?.attr("href").orEmpty().takeIf { it.isEmpty() || policy?.allowBase(resolveUrl(url, it)) != false }
                .orEmpty().also { baseHref = it }
            "root" -> return ref(el.firstElementChild())
            "last" -> return ref(el.lastElementChild())
            "childElementCount" -> return el.childrenSize().toString()
            "children" -> return el.children.joinToString(",", transform = ::ref)
            "attrs" -> return el.attributes?.joinToString(" ") { it.key }.orEmpty()
            "insert" -> insert(el, nodes[key.toInt()], nodes[value.toInt()])
            "append" -> insert(el, nodes[key.toInt()])
            "replace", "replaceFragment" -> return replace(el, nodes[key.toInt()], nodes[value.toInt()], op == "replaceFragment")
            "namespace" -> return el.tag.namespace
            "tag" -> return el.tagName.uppercase()
            "id" -> return ref(el.byId(key))
            "closest" -> return ref(closest(el, key, false))
            "matches" -> return if (closest(el, key, true) === el) "1" else "0"
            "xpath" -> {
                val path = paths[key] ?: DescendantPath.compile(key)?.also {
                    if (paths.size < 64) paths[key] = it
                } ?: return "?"
                if (value == "compile") return ""
                val root = if (key.startsWith('/')) el.treeRoot() else el
                return path.select(root).joinToString(",", transform = ::ref)
            }
            "first" -> return select(el, key, true)
            "all" -> return select(el, key, false)
            "set", "delete" -> {
                val name = ParseSettings.normalName(key)
                if ((name == "href" || name == "rel") && sheets.isNotEmpty()) sheets.remove(el)
                if (styles != null && (op == "set" || el.hasAttr(name))) styles?.attributeChanged(el, name)
                when (name) {
                    "id" -> ids = null
                    "href" -> if (el.normalName() == "base") baseHref = null
                }
                if (op == "set") el.attr(key, value) else el.attributes?.removeForScript(key.lowercase())
            }
            "attribute" -> {
                val attr = el.attr(key)
                return if (attr.isNotEmpty() || el.hasAttr(key)) "+$attr" else ""
            }
            "html" -> return el.html
            "adjacent" -> adjacent(el, key, value)
            "adjacentNodes" -> return adjacent(el, key, value).joinToString(",", transform = ::typed)
            "setHTML" -> replaceHtml(el, key)
            "text" -> return el.textContent()
            "innerText" -> return when (el.normalName()) {
                "style", "script" -> el.textContent()
                else -> el.wholeText
            }
            "setText" -> {
                if (el.firstElementChild() != null) invalidateTree()
                if (el.normalName() == "style") styles?.styleTextChanged(el)
                el.empty()
                if (key.isNotEmpty()) el.appendChild(TextNode(key))
            }
            "inlineStyle" -> return inlineProperty(el.attr("style"), key)
            "editStyle" -> return editStyle(el.attr("style"), key, value)?.let { "+$it" }.orEmpty()
            "sheetRules" -> return styles().inlineSheet(el).rules.joinToString("\u0000")
            "insertRule", "deleteRule" -> {
                val sheet = styles().inlineSheet(el)
                val error = sheet.edit(key.toIntOrNull() ?: return "IndexSizeError", value.takeIf { op == "insertRule" })
                if (error != null) return error
                styles().invalidate()
            }
            "computed" -> return styles().computed(el, key, value)
            "scrollHeight" -> return styles().scrollHeight(el).toString()
            "box" -> return styles().box(el).let { if (it === BoxLayout.hidden) "" else it.serialize() }
            else -> throw IllegalArgumentException("Unknown DOM operation")
        }
        return ""
    }

}

// Matching child counts keep the two pre-order traversals in sync, even for deep trees.
// Documents and fragments have JS wrappers whose backing elements are not part of the comparison.
private fun Node.sameSubtree(other: Node, childrenOnly: Boolean): Boolean {
    val peers = other.nodeStream().iterator()
    return nodeStream().all { node ->
        val peer = peers.next()
        when {
            node.childNodeSize() != peer.childNodeSize() -> false
            childrenOnly && node === this -> true
            else -> node.sameContent(peer)
        }
    }
}

private fun Node.sameContent(other: Node): Boolean = when {
    this is Element && other is Element ->
        normalName() == other.normalName() && tag.namespace == other.tag.namespace && sameAttributes(other)
    this is Element || other is Element -> false
    this is DocumentType || other is DocumentType -> this is DocumentType && other is DocumentType
    // Data nodes and ordinary text share the JS Text prototype.
    else -> (this is Comment) == (other is Comment) && nodeValue() == other.nodeValue()
}

private fun Element.sameAttributes(other: Element): Boolean {
    val visible = attributes
    if ((visible?.size ?: 0) != (other.attributes?.size ?: 0)) return false
    return visible == null || visible.all { other.attributeOrNull(it.key) == it.value }
}

/** Scan only as far as the first match. Later lookups reuse the prefix in document order. */
private class DocumentIds(private val root: Element) {
    private val firstById = mutableMapOf<String, Element>()
    private val remaining = root.stream().drop(1).iterator()

    fun find(id: String): Element? {
        firstById[id]?.let { return it }
        while (firstById.size < MAX_INDEXED_IDS) {
            if (!remaining.hasNext()) return null
            val element = remaining.next()
            val key = element.id()
            if (key.isEmpty()) continue
            val first = firstById.getOrPut(key) { element }
            if (key == id) return first
        }
        // Keep the index bounded even for pages with a different ID on every node.
        return root.stream().firstOrNull { it !== root && it.id() == id }
    }

    private companion object {
        const val MAX_INDEXED_IDS = 8192
    }
}

// Raw text includes script and style data, but no synthetic line breaks for <br>.
internal fun Element.textContent(): String {
    val first = firstChild() ?: return ""
    if (childNodeSize() == 1 && (first is DataNode || first is TextNode)) return first.nodeValue()
    return buildString {
        traverse { node, _ ->
            if (node is DataNode || node is TextNode) append(node.nodeValue())
        }
    }
}
