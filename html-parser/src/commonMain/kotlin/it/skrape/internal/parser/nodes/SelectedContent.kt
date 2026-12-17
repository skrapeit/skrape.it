package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_SVG

// Static selectedcontent update when a select leaves the stack. Do not copy executable subtrees.
internal fun Element.populateSelectedContent(doc: Document, budget: Int): Int {
    val targets = mutableListOf<Element>()
    val options = mutableListOf<Element>()
    var firstEnabled: Element? = null
    var selected: Element? = null
    val stack = ArrayDeque<Element>()
    stack.addLast(this)
    while (stack.isNotEmpty()) {
        val node = stack.removeLast()
        if (node !== this && node.tag().namespace() == NAMESPACE_HTML) {
            when (node.normalName()) {
                "select", "datalist" -> continue
                "selectedcontent" -> {
                    targets.add(node)
                    continue
                }
                "option" -> {
                    options.add(node)
                    if (node.hasAttr("selected")) selected = node
                    if (firstEnabled == null && !node.hasAttr("disabled") &&
                        !(node.parent()?.let { it.nameIs("optgroup") && it.hasAttr("disabled") } ?: false)
                    ) firstEnabled = node
                    continue
                }
            }
        }
        for (i in node.childNodeSize() - 1 downTo 0) {
            (node.childNode(i) as? Element)?.let { stack.addLast(it) }
        }
    }

    val multiple = hasAttr("multiple")
    if (selected == null && (attr("size").toIntOrNull() ?: 1) <= 1) selected = firstEnabled
    var remaining = budget
    for (target in targets) {
        target.empty()
        if (multiple) {
            for (option in options) {
                remaining -= 1 + (option.attributes?.size() ?: 0)
                require(remaining >= 0) { "Selected content exceeds the document copy budget" }
                val clone = Element(option.tag(), null, option.attributes?.clone())
                target.appendChild(clone)
                remaining = copyOption(option, clone, doc, remaining)
            }
        } else if (selected != null) {
            remaining = copyOption(selected, target, doc, remaining)
        }
    }
    return remaining
}

private data class CopyFrame(val from: Element, val to: Element)

private fun copyOption(source: Element, target: Element, doc: Document, budget: Int): Int {
    var remaining = budget
    val stack = ArrayDeque<CopyFrame>()
    stack.addLast(CopyFrame(source, target))
    while (stack.isNotEmpty()) {
        val (from, to) = stack.removeLast()
        for (i in 0 until from.childNodeSize()) {
            val child = from.childNode(i)
            if (child is Element) {
                if (child.elementIs("script", NAMESPACE_SVG) ||
                    child.tag().namespace() == NAMESPACE_HTML && child.normalName() in excludedElements
                ) continue
                remaining -= child.attributes?.size() ?: 0
            }
            require(--remaining >= 0) { "Selected content exceeds the document copy budget" }
            val clone = when (child) {
                is TemplateElement -> TemplateElement(child.tag(), child.attributes?.clone(), doc.baseUri())
                    .also(doc::registerTemplate)
                is Element -> Element(child.tag(), null, child.attributes?.clone())
                is CDataNode -> CDataNode(child.getWholeText())
                is TextNode -> TextNode(child.getWholeText())
                is DataNode -> DataNode(child.getWholeData())
                is Comment -> Comment(child.getData())
                is ProcessingInstruction -> ProcessingInstruction(child.target, child.data)
                else -> continue
            }
            to.appendChild(clone)
            if (child is Element && clone is Element) {
                stack.addLast(CopyFrame(child.serializationTarget(), clone.insertionTarget()))
            }
        }
    }
    return remaining
}

private val excludedElements = setOf("script", "frame", "iframe", "embed", "object")
