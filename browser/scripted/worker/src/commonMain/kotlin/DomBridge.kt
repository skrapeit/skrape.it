package it.skrape.script.host

import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.HtmlTreeBuilder
import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.select.Evaluator
import it.skrape.internal.parser.select.QueryParser

/** Handles are local to one document. Moving a node must preserve its JS identity. */
internal class DomBridge {
    private val handles = HashMap<Node, Int>()
    private val nodes = mutableListOf<Node>()
    private val selectors = mutableMapOf<String, Evaluator>()

    fun attach(document: Document) {
        if (nodes.isEmpty()) ref(document)
        require(nodes.first() === document) { "A page cannot change document" }
    }

    fun clear() {
        nodes.clear()
        handles.clear()
        selectors.clear()
    }

    fun ref(node: Node?): String {
        if (node == null) return "-1"
        return handles.getOrPut(node) {
            require(nodes.size < 100_000) { "Node handle limit" }
            nodes.add(node)
            nodes.lastIndex
        }.toString()
    }

    private fun typed(node: Node?): String = when (node) {
        null, is Element -> ref(node)
        is Comment -> "c" + ref(node)
        is DocumentType -> "d" + ref(node)
        else -> "t" + ref(node)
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
        val result = if (first) null else StringBuilder()
        for (item in root.stream()) {
            if (item === root || !evaluator.matches(root, item)) continue
            if (result == null) return@query ref(item)
            if (result.isNotEmpty()) result.append(',')
            result.append(ref(item))
        }
        result?.toString() ?: "-1"
    }

    private fun Element.byId(id: String): Element? =
        if (id.isEmpty()) null else stream().firstOrNull { it !== this && it.id() == id }

    private fun insert(parent: Element, child: Node, before: Node? = null) {
        require(before == null || before.parent() === parent) { "Not a child" }
        require(child !is Document && child !is DocumentType)
        var ancestor: Element? = parent
        while (ancestor != null) {
            require(ancestor !== child) { "DOM cycle" }
            ancestor = ancestor.parent()
        }
        if (child === before) return
        if (before == null) parent.appendChild(child) else before.before(child)
    }

    private fun adjacent(element: Element, position: String, html: String) {
        val outside = position == "beforebegin" || position == "afterend"
        val parent = if (outside) requireNotNull(element.parent()) else element
        val before = when (position) {
            "beforebegin" -> element
            "afterend" -> element.nextSibling()
            "afterbegin" -> parent.firstChild()
            "beforeend" -> null
            else -> error("Invalid insertion position")
        }
        val fragments = Parser(HtmlTreeBuilder()).apply { scriptingEnabled = true }
        for (node in fragments.parseFragmentInput(html, parent, parent.baseUri).toList()) {
            insert(parent, node, before)
        }
    }

    private fun replaceHtml(element: Element, html: String) {
        val fragments = Parser(HtmlTreeBuilder()).apply { scriptingEnabled = true }
        val children = fragments.parseFragmentInput(html, element, element.baseUri).toList()
        val target = element.insertionTarget()
        target.empty()
        for (node in children) target.appendChild(node)
    }

    fun apply(op: String, id: Int, key: String, value: String, url: String): String {
        val node = nodes[id]
        when (op) {
            "create" -> return ref(if (key.equals("template", true)) TemplateElement(
                it.skrape.internal.parser.Tag.valueOf("template", Parser.NAMESPACE_HTML), Attributes(), url,
            ) else Element(key.lowercase()))
            "template" -> return ref((node as TemplateElement).content)
            "newText" -> return ref(TextNode(key))
            "newComment" -> return ref(Comment(key))
            "parseDoc" -> return ref(if (value == "text/html") Parser.parse(key, url) else Parser.xmlParser().parseInput(key, url))
            "newDoc" -> return ref(Parser.parse("<!doctype html><html><head></head><body></body></html>", url))
            "parent" -> return ref(node.parent())
            "previous" -> return typed(node.previousSibling())
            "next" -> return typed(node.nextSibling())
            "firstNode" -> return typed(node.firstChild())
            "lastNode" -> return typed(if (node.childNodeSize() == 0) null else node.childNode(node.childNodeSize() - 1))
            "childNodes" -> return node.childNodes().joinToString(",", transform = ::typed)
            "data" -> return node.nodeValue()
            "setData" -> {
                require(node is TextNode || node is DataNode || node is Comment)
                node.coreValue(key)
                return ""
            }
            "remove" -> {
                node.remove()
                return ""
            }
            "after" -> {
                val child = nodes[key.toInt()]
                if (child !== node) node.parentRef?.let { insert(it, child, node.nextSibling()) }
                return ""
            }
        }
        val el = node as Element
        when (op) {
            "root" -> return ref(el.firstElementChild())
            "last" -> return ref(el.lastElementChild())
            "children" -> return el.children.joinToString(",", transform = ::ref)
            "attrs" -> return el.attributes?.joinToString(" ") { it.key }.orEmpty()
            "insert" -> insert(el, nodes[key.toInt()], nodes[value.toInt()])
            "append" -> insert(el, nodes[key.toInt()])
            "tag" -> return el.tagName.uppercase()
            "id" -> return ref(el.byId(key))
            "closest" -> return ref(closest(el, key, false))
            "matches" -> return if (closest(el, key, true) === el) "1" else "0"
            "first" -> return select(el, key, true)
            "all" -> return select(el, key, false)
            "set" -> el.attr(key, value)
            "delete" -> el.attributes?.removeForScript(key.lowercase())
            "attribute" -> {
                val attr = el.attr(key)
                return if (attr.isNotEmpty() || el.hasAttr(key)) "+$attr" else ""
            }
            "html" -> return el.html
            "adjacent" -> adjacent(el, key, value)
            "setHTML" -> replaceHtml(el, key)
            "text" -> return if (el.normalName() == "script") el.data() else el.wholeText
            "setText" -> {
                el.empty()
                if (key.isNotEmpty()) el.appendChild(TextNode(key))
            }
            "flowTop" -> return estimatedTop(el).toString()
            else -> throw IllegalArgumentException("Unknown DOM operation")
        }
        return ""
    }

    // Estimate a document-flow offset for viewport-triggered scripts. No CSS box layout.
    private fun estimatedTop(target: Element): Int {
        val root = target.ownerDocument() ?: return 0
        var rows = 0
        for (el in root.stream()) {
            if (el === target) break
            if (el.normalName() in lineBreaks && !el.hasAttr("hidden")) rows++
        }
        return rows * 18
    }

    private companion object {
        val lineBreaks = setOf("p", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "br", "dt", "dd")
    }
}
