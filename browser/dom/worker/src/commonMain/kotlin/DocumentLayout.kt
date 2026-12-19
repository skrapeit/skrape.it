package it.skrape.script.host

import it.skrape.browser.protocol.WorkerWire
import it.skrape.internal.parser.nodes.Document
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.TemplateElement
import it.skrape.internal.parser.nodes.selectDescendants

// Keep the frame independent of page scripts and attributes. A parent always precedes its children.
internal fun DocumentStyles.layout(
    document: Document,
    preview: Preview? = null,
    declarations: ShadowDeclarations? = null,
): String = buildString {
    val indices = mutableMapOf<Element, Int>()
    for (element in document.selectDescendants("body, body *")) {
        if (element is TemplateElement && declarations?.claim(element) == true) continue
        if (indices.size == WorkerWire.BOXES) {
            append('+')
            break
        }
        val parent = indices[element.parentRef] ?: -1
        indices[element] = indices.size
        val box = box(element)
        val hidden = box === BoxLayout.hidden || get(element, "visibility") == "hidden"
        preview?.add(this@layout, element, indices.size - 1, hidden)
        val name = element.normalName().take(64).takeIf { tag.matches(it) } ?: "?"
        append(parent).append(' ').append(name).append(' ').append(if (hidden) 1 else 0)
        append(' ').append(box.x).append(' ').append(box.y)
        append(' ').append(box.width).append(' ').append(box.height).append('\n')
    }
    check(length <= WorkerWire.LAYOUT_BYTES)
}

private val tag = Regex("[a-z0-9:_-]+")
