package it.skrape.script.host

import it.skrape.internal.parser.Parser
import it.skrape.internal.parser.nodes.*

/** CSS pixels, in document coordinates. A hidden or detached subtree has no box. */
internal class Box(
    val x: Double,
    val y: Double,
    val width: Double,
    val height: Double,
    val padding: Insets = Insets.zero,
    val border: Insets = Insets.zero,
    val fixed: Boolean = false,
) {
    val contentLeft = x + border.left + padding.left
    val contentTop = y + border.top + padding.top
    val contentWidth = (width - padding.horizontal - border.horizontal).coerceAtLeast(0.0)
    val contentHeight = (height - padding.vertical - border.vertical).coerceAtLeast(0.0)

    fun serialize(): String = listOf(
        x, y, width, height, width - border.horizontal, height - border.vertical,
        contentWidth, contentHeight, padding.left, padding.top, if (fixed) 1 else 0,
    ).joinToString(",")
}

internal class Insets(
    val top: Double = 0.0,
    val right: Double = 0.0,
    val bottom: Double = 0.0,
    val left: Double = 0.0,
) {
    val horizontal get() = left + right
    val vertical get() = top + bottom

    companion object {
        val zero = Insets()
    }
}

/** Advance block and flex flows only through the last requested sibling. */
internal class BoxLayout(
    private val css: (Element, String) -> String,
    private val hasDeclarations: (Element) -> Boolean,
) {
    private val viewport = Box(0.0, 0.0, 1280.0, 720.0)
    private val boxes = mutableMapOf<Element, Box>()
    private val flows = mutableMapOf<Element, Flow>()

    private class Flow(
        element: Element,
        val horizontal: Boolean = false,
        val gap: Double = 0.0,
        val lineGap: Double = 0.0,
        val wrap: Boolean = false,
    ) {
        val siblings = element.children.iterator()
        var cursor = 0.0
        var line = 0.0
        private var tallest = 0.0
        private var occupied = false

        fun place(width: Double, height: Double, available: Double) {
            if (wrap && occupied && cursor + width > available) {
                line += tallest + lineGap
                cursor = 0.0
                tallest = 0.0
            }
            occupied = true
            tallest = maxOf(tallest, height)
        }
    }

    fun clear() {
        boxes.clear()
        flows.clear()
    }

    fun box(target: Element): Box {
        boxes[target]?.let { return it }
        val path = ArrayDeque<Element>()
        var node = target
        while (node !is Document && node !in boxes) {
            path.addFirst(node)
            node = node.parentRef ?: return hidden
        }
        var parent = boxes[node] ?: viewport
        for (child in path) {
            if (parent === hidden) return hidden
            val flow = flows.getOrPut(node) { flow(node, parent) }
            while (flow.siblings.hasNext()) {
                val sibling = flow.siblings.next()
                boxes[sibling] = measure(sibling, parent, flow)
                if (sibling === child) break
            }
            parent = boxes[child] ?: return hidden
            node = child
        }
        return parent
    }

    private fun flow(element: Element, box: Box): Flow {
        if (element is Document || css(element, "display") != "flex") return Flow(element)
        val gap = css(element, "gap")
        fun spacing(property: String, fallback: String, reference: Double) =
            (pixels(css(element, property).ifEmpty { fallback }, reference) ?: 0.0).coerceAtLeast(0.0)
        val rowGap = spacing("row-gap", gap.substringBefore(' '), box.contentHeight)
        val wrap = css(element, "flex-wrap")
        val direction = css(element, "flex-direction")
        if (direction == "column") return Flow(element, gap = rowGap)
        if ((direction.isNotEmpty() && direction != "row") || wrap == "wrap-reverse") return Flow(element)
        val columnGap = spacing("column-gap", gap.substringAfterLast(' '), box.contentWidth)
        return Flow(element, horizontal = true, gap = columnGap, lineGap = rowGap, wrap = wrap == "wrap")
    }

    private fun measure(el: Element, parent: Box, flow: Flow): Box {
        val display = css(el, "display")
        if (display == "none") return hidden
        val autoHeight = when (el.normalName()) {
            "html", "body" -> viewport.height
            "p", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "br", "dt", "dd" -> 18.0
            else -> 0.0
        }
        val canvas = el.elementIs("canvas", Parser.NAMESPACE_HTML)
        if (!flow.horizontal && flow.gap == 0.0 && !canvas && !hasDeclarations(el) && !el.hasAttr("width") && !el.hasAttr("height")) {
            val width = if (display == "block") parent.contentWidth else 0.0
            val top = parent.contentTop + flow.cursor
            flow.cursor += autoHeight
            return Box(parent.contentLeft, top, width, autoHeight, fixed = parent.fixed)
        }
        val position = css(el, "position")
        val fixed = position == "fixed"
        val container = if (fixed) viewport else parent
        val available = container.contentWidth
        fun length(key: String, reference: Double = available) = pixels(css(el, key), reference)
        fun insets(prefix: String, suffix: String = ""): Insets {
            fun side(name: String): Double {
                val size = length("$prefix-$name$suffix") ?: 0.0
                return if (prefix == "margin") size else size.coerceAtLeast(0.0)
            }
            return Insets(side("top"), side("right"), side("bottom"), side("left"))
        }

        val margin = insets("margin")
        val padding = insets("padding")
        val border = insets("border", "-width")
        val horizontal = padding.horizontal + border.horizontal
        val vertical = padding.vertical + border.vertical
        val borderBox = css(el, "box-sizing") == "border-box"
        fun size(key: String, reference: Double, edges: Double, auto: Double): Double {
            val value = length(key, reference) ?: if (canvas) {
                el.attr(key).trimStart().removePrefix("+").takeWhile { it in '0'..'9' }.toIntOrNull()?.toDouble()
            } else {
                el.attr(key).toDoubleOrNull()?.takeIf(Double::isFinite)
            }
            if (value == null) return auto.coerceAtLeast(edges)
            return if (borderBox) value.coerceAtLeast(edges) else value.coerceAtLeast(0.0) + edges
        }
        val autoWidth = when {
            canvas -> 300.0 + horizontal
            display == "block" || display == "flex" -> available - margin.horizontal
            else -> 0.0
        }
        val width = size("width", available, horizontal, autoWidth)
        val height = size("height", container.contentHeight, vertical, if (canvas) 150.0 + vertical else autoHeight)
        val floating = fixed || position == "absolute"
        val left = if (position == "static") 0.0 else length("left") ?: 0.0
        val top = if (position == "static") 0.0 else length("top", container.contentHeight) ?: 0.0
        val outerWidth = width + margin.horizontal
        val outerHeight = height + margin.vertical
        if (!floating && flow.wrap) flow.place(outerWidth, outerHeight, available)
        val x = container.contentLeft + margin.left + left + if (!floating && flow.horizontal) flow.cursor else 0.0
        val y = container.contentTop + margin.top + top + when {
            floating -> 0.0
            flow.horizontal -> flow.line
            else -> flow.cursor
        }
        if (!floating) flow.cursor += (if (flow.horizontal) outerWidth else outerHeight) + flow.gap
        return Box(x, y, width, height, padding, border, fixed || parent.fixed)
    }

    companion object {
        val hidden = Box(0.0, 0.0, 0.0, 0.0)

        private fun pixels(value: String, reference: Double): Double? {
            fun amount(unit: String) = value.dropLast(unit.length).toDoubleOrNull()?.takeIf(Double::isFinite)
            return when {
                value == "0" -> 0.0
                value.endsWith("px") -> amount("px")
                value.endsWith("%") -> amount("%")?.times(reference / 100)
                value.endsWith("rem") -> amount("rem")?.times(16)
                value.endsWith("vw") -> amount("vw")?.times(12.8)
                value.endsWith("vh") -> amount("vh")?.times(7.2)
                else -> null
            }
        }
    }
}
