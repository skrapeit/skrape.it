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
    private val joined = mutableSetOf<Element>()

    private class Flow(
        element: Element,
        val flex: Boolean = false,
        val horizontal: Boolean = false,
        val gap: Double = 0.0,
        val lineGap: Double = 0.0,
        val wrap: Boolean = false,
    ) {
        val siblings = element.children.iterator()
        var cursor = 0.0
        var line = 0.0
        var previousBottom = 0.0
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
        joined.clear()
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
        if (direction == "column") return Flow(element, flex = true, gap = rowGap)
        if ((direction.isNotEmpty() && direction != "row") || wrap == "wrap-reverse") return Flow(element)
        val columnGap = spacing("column-gap", gap.substringAfterLast(' '), box.contentWidth)
        return Flow(element, flex = true, horizontal = true, gap = columnGap, lineGap = rowGap, wrap = wrap == "wrap")
    }

    private fun firstInFlow(parent: Element): Element? {
        for (index in 0 until parent.childNodeSize()) {
            when (val child = parent.childNode(index)) {
                is TextNode -> if (!child.isBlank()) return null
                is Element -> {
                    if (css(child, "display") == "none") continue
                    val position = css(child, "position")
                    if (position != "fixed" && position != "absolute") return child
                }
            }
        }
        return null
    }

    // Adjoining block margins share the largest positive and most negative contributions.
    // Charge a first child's margin to its parent once, even through nested wrappers.
    private fun blockStart(el: Element, top: Double, previous: Double, reference: Double): Double {
        if (el in joined) return 0.0
        var positive = maxOf(0.0, previous, top)
        var negative = minOf(0.0, previous, top)
        var node = el
        while (node.normalName() != "html" && css(node, "display") == "block" && node.childNodeSize() > 0) {
            if ((pixels(css(node, "padding-top"), reference) ?: 0.0) > 0.0 ||
                (pixels(css(node, "border-top-width"), reference) ?: 0.0) > 0.0 ||
                css(node, "overflow").let { it.isNotEmpty() && it != "visible" }
            ) break
            val child = firstInFlow(node) ?: break
            if (css(child, "display") != "block") break
            joined.add(child)
            val margin = pixels(css(child, "margin-top"), reference) ?: 0.0
            positive = maxOf(positive, margin)
            negative = minOf(negative, margin)
            node = child
        }
        return positive + negative - previous
    }

    private fun lineHeight(el: Element): Double {
        val font = pixels(css(el, "font-size"), 16.0) ?: 16.0
        val height = css(el, "line-height")
        val scale = height.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        return (pixels(height, font) ?: font * (scale ?: 1.125)).coerceAtLeast(0.0)
    }

    private fun measure(el: Element, parent: Box, flow: Flow): Box {
        val display = css(el, "display")
        if (display == "none") return hidden
        val autoHeight = when (el.normalName()) {
            "html", "body" -> viewport.height
            "p", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "br", "dt", "dd" -> lineHeight(el)
            else -> 0.0
        }
        val canvas = el.elementIs("canvas", Parser.NAMESPACE_HTML)
        if (!flow.horizontal && flow.gap == 0.0 && !canvas && !hasDeclarations(el) && !el.hasAttr("width") && !el.hasAttr("height")) {
            val width = if (display == "block") parent.contentWidth else 0.0
            val margin = if (!flow.flex && display == "block") {
                blockStart(el, 0.0, flow.previousBottom, width)
            } else {
                0.0
            }
            flow.previousBottom = 0.0
            val top = parent.contentTop + flow.cursor + margin
            flow.cursor += autoHeight + margin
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
        val height = size("height", container.contentHeight, vertical, (if (canvas) 150.0 else autoHeight) + vertical)
        val floating = fixed || position == "absolute"
        val left = if (position == "static") 0.0 else length("left") ?: 0.0
        val top = if (position == "static") 0.0 else length("top", container.contentHeight) ?: 0.0
        val outerWidth = width + margin.horizontal
        val block = display == "block" || display == "flex"
        val collapse = !floating && !flow.flex && block
        val start = if (collapse) blockStart(el, margin.top, flow.previousBottom, width - horizontal) else margin.top
        if (!floating) flow.previousBottom = if (collapse) margin.bottom else 0.0
        val outerHeight = height + start + margin.bottom
        if (!floating && flow.wrap) flow.place(outerWidth, outerHeight, available)
        val x = container.contentLeft + margin.left + left + if (!floating && flow.horizontal) flow.cursor else 0.0
        val y = container.contentTop + start + top + when {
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
                value.endsWith("vw") -> amount("vw")?.times(12.8)
                value.endsWith("vh") -> amount("vh")?.times(7.2)
                else -> null
            }
        }
    }
}
