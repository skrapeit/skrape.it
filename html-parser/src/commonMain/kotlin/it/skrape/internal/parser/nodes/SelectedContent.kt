package it.skrape.internal.parser.nodes

import it.skrape.internal.parser.Parser.Companion.NAMESPACE_HTML
import it.skrape.internal.parser.Parser.Companion.NAMESPACE_SVG

// Static selectedcontent update when a select leaves the stack. Do not copy executable subtrees.
internal fun Element.populateSelectedContent(doc: Document, budget: Int): Int {
    val targets = mutableListOf<Element>()
    val options = mutableListOf<Element>()
    val stack = ArrayDeque<Element>()
    stack.addLast(this)
    while (stack.isNotEmpty()) {
        val node = stack.removeLast()
        val name = node.normalName().takeIf { node !== this && node.tag.namespace == NAMESPACE_HTML }
        when (name) {
            "select", "datalist" -> Unit
            "selectedcontent" -> targets.add(node)
            "option" -> options.add(node)
            else -> for (i in node.childNodeSize() - 1 downTo 0) {
                (node.childNode(i) as? Element)?.let(stack::addLast)
            }
        }
    }
    return fillTargets(targets, options, doc, budget)
}

private fun Element.enabledOption(): Boolean =
    !hasAttr("disabled") && parent()?.let { it.nameIs("optgroup") && it.hasAttr("disabled") } != true

private fun Element.fillTargets(
    targets: List<Element>,
    options: List<Element>,
    doc: Document,
    budget: Int,
): Int {
    val multiple = hasAttr("multiple")
    val selected = options.lastOrNull { it.hasAttr("selected") }
        ?: if ((attr("size").toIntOrNull() ?: 1) <= 1) options.firstOrNull { it.enabledOption() } else null
    var remaining = budget
    for (target in targets) {
        target.empty()
        if (multiple) {
            for (option in options) {
                remaining -= 1 + (option.attributes?.size ?: 0)
                require(remaining >= 0) { "Selected content exceeds the document copy budget" }
                val clone = Element(option.tag, null, option.attributes?.clone())
                target.appendChild(clone)
                remaining = copyOption(option, clone, doc, remaining)
            }
        } else if (selected != null) {
            remaining = copyOption(selected, target, doc, remaining)
        }
    }
    return remaining
}

private fun copyOption(source: Element, target: Element, doc: Document, budget: Int): Int {
    var remaining = budget
    source.copyChildrenTo(target, Element::serializationTarget) { child ->
        val clone = child.cloneForOption(doc) ?: return@copyChildrenTo null
        remaining -= 1 + ((child as? Element)?.attributes?.size ?: 0)
        require(remaining >= 0) { "Selected content exceeds the document copy budget" }
        clone
    }
    return remaining
}

private val excludedElements = setOf("script", "frame", "iframe", "embed", "object")

private fun Node.cloneForOption(doc: Document): Node? = when (val child = this) {
    is TemplateElement -> TemplateElement(child.tag, child.attributes?.clone(), doc.baseUri)
        .also(doc::registerTemplate)
    is Element -> if (child.excludedFromOptions()) null else Element(child.tag, null, child.attributes?.clone())
    is CDataNode -> CDataNode(child.getWholeText())
    is TextNode -> TextNode(child.getWholeText())
    is DataNode -> DataNode(child.getWholeData())
    is Comment -> Comment(child.getData())
    is ProcessingInstruction -> ProcessingInstruction(child.target, child.data)
    else -> null
}

private fun Element.excludedFromOptions() =
    elementIs("script", NAMESPACE_SVG) || tag.namespace == NAMESPACE_HTML && normalName() in excludedElements
