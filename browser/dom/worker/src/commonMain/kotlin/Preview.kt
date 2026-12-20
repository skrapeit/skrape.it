package it.skrape.script.host

import it.skrape.browser.protocol.PreviewWire
import it.skrape.internal.parser.nodes.Element
import it.skrape.internal.parser.nodes.TextNode
import it.skrape.internal.parser.select.NodeVisitor

// Lengths count UTF-16 code units on both sides. No reserved separators in CSS or page text.
internal class Preview {
    private val styles = mutableMapOf<List<String>, Int>()
    private val fields = StringBuilder()
    private val visible = mutableMapOf<Element, Int>()
    private var root: Element? = null
    private var styleBudget = PreviewWire.STYLE_CHARS
    private var textBudget = PreviewWire.TEXT_CHARS
    private var runs = 0
    private var truncated = false

    fun add(css: DocumentStyles, element: Element, index: Int, hidden: Boolean) {
        if (index == 0) root = element
        if (!hidden) visible[element] = index
        val values = PreviewWire.properties.map { name ->
            val value = css.computed(element, name)
            if (value.length <= PreviewWire.VALUE_CHARS) value else {
                truncated = true
                ""
            }
        }
        val id = styles[values]
        if (id != null) {
            number(id)
            return
        }
        number(styles.size)
        styles[values] = styles.size
        for (value in values) {
            if (value.length > styleBudget) {
                truncated = true
                field("")
            } else {
                styleBudget -= value.length
                field(value)
            }
        }
    }

    fun finish(): String {
        root?.let { body ->
            NodeVisitor { node, _ ->
                when (node) {
                    is TextNode -> visible[node.parentRef]?.let { run(it, node.getWholeText()) }
                    is Element -> if (node.normalName() == "br") visible[node]?.let { run(it, "\n") }
                }
            }.traverse(body)
        }
        fields.append(if (truncated) '+' else '.')
        return fields.toString()
    }

    private fun run(owner: Int, value: String) {
        if (value.isEmpty()) return
        if (runs >= PreviewWire.RUNS || value.length > textBudget) {
            truncated = true
            return
        }
        runs++
        textBudget -= value.length
        number(owner)
        field(value)
    }

    private fun number(value: Int) {
        fields.append(value).append(':')
    }

    private fun field(value: String) {
        number(value.length)
        fields.append(value)
    }
}
