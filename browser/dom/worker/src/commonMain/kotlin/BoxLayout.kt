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

/** Advance block, flex and grid flows only through the last requested sibling. */
internal class BoxLayout(
    private val css: (Element, String) -> String,
    private val hasDeclarations: (Element) -> Boolean,
) {
    private val viewport = Box(0.0, 0.0, Viewport.WIDTH.toDouble(), Viewport.HEIGHT.toDouble())
    private val boxes = mutableMapOf<Element, Box>()
    private val scrollHeights = mutableMapOf<Element, Double>()
    private val flows = mutableMapOf<Element, Flow>()
    private val joined = mutableSetOf<Element>()

    private enum class Direction { Block, Row, Column }

    private class Flow(
        element: Element,
        val direction: Direction = Direction.Block,
        val gap: Double = 0.0,
        val lineGap: Double = 0.0,
        val wrap: Boolean = false,
        val columns: DoubleArray? = null,
        val rowHeight: Double? = null,
        val flex: FlexLine? = null,
    ) {
        val horizontal get() = direction == Direction.Row
        val siblings = element.children.iterator()
        var cursor = 0.0
        var line = 0.0
        var previousBottom = 0.0
        private var tallest = 0.0
        private var count = 0
        val trackWidth get() = columns?.let { it[count % it.size] }

        fun place(width: Double, height: Double, available: Double) {
            val nextRow = if (columns == null) cursor + width > available else count % columns.size == 0
            if (count > 0 && nextRow) {
                line += (rowHeight ?: tallest) + lineGap
                cursor = 0.0
                tallest = 0.0
            }
            tallest = maxOf(tallest, height)
            count++
        }
    }

    fun clear() {
        boxes.clear()
        scrollHeights.clear()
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

    // Resolve overflow only when requested. A document scroll read must not
    // change the viewport that percentage heights are measured against.
    fun scrollHeight(element: Element): Double = scrollHeights.getOrPut(element) {
        val bounds = box(element)
        if (bounds === hidden) return@getOrPut 0.0
        val top = bounds.y + bounds.border.top
        var bottom = bounds.y + bounds.height - bounds.border.bottom
        for (child in element.children) {
            val childBox = box(child)
            if (childBox === hidden || childBox.fixed != bounds.fixed) continue
            val height = if (element.normalName() == "html" && child.normalName() == "body") {
                scrollHeight(child) + childBox.border.vertical
            } else {
                childBox.height
            }
            bottom = maxOf(bottom, childBox.y + height + bounds.padding.bottom)
        }
        bottom - top
    }

    private fun flow(element: Element, box: Box): Flow {
        if (element is Document || css(element, "display") != "flex") return Flow(element)
        val wrap = css(element, "flex-wrap")
        val direction = css(element, "flex-direction")
        val row = direction != "column"
        if (row && (direction !in rowDirections || wrap == "wrap-reverse")) return Flow(element)
        val justify = css(element, "justify-content")
        val align = css(element, "align-items")
        // Keep ordinary and wrapping rows lazy. Limit sibling lookahead on very wide trees.
        val arrange = wrap != "wrap" && element.childNodeSize() <= 1024 && (
            justify.isNotEmpty() || align.isNotEmpty() || element.children.any {
                css(it, "flex-grow").isNotEmpty() || css(it, "flex-basis").isNotEmpty() || css(it, "align-self").isNotEmpty()
            }
        )
        val flex = if (arrange) FlexLine(row, justify, align) else null
        val flow = Flow(
            element, if (row) Direction.Row else Direction.Column,
            gap = if (row) columnGap(element, box.contentWidth) else rowGap(element, box.contentHeight),
            lineGap = rowGap(element, box.contentHeight), wrap = row && wrap == "wrap", flex = flex,
        )
        if (flex != null) {
            for (child in flow.siblings) boxes[child] = measure(child, box, flow)
            flex.place(box, flow.cursor - flow.gap, boxes) { child, placed ->
                if (child in flows) flows[child] = grid(child, placed.contentWidth, placed.contentHeight)
            }
        }
        return flow
    }

    private fun rowGap(el: Element, height: Double) =
        gap(css(el, "row-gap").ifEmpty { css(el, "gap").substringBefore(' ') }, height)

    private fun columnGap(el: Element, width: Double) =
        gap(css(el, "column-gap").ifEmpty { css(el, "gap").substringAfterLast(' ') }, width)

    private fun gap(value: String, reference: Double) = pixels(value, reference)?.coerceAtLeast(0.0) ?: 0.0

    private fun grid(el: Element, width: Double, height: Double): Flow {
        val gap = columnGap(el, width)
        val columns = gridColumns(css(el, "grid-template-columns"), width, gap) { el.children.count(::inFlow) } ?: return Flow(el)
        return Flow(
            el, Direction.Row, gap = gap, lineGap = rowGap(el, height),
            columns = columns, rowHeight = pixels(css(el, "grid-auto-rows"), height)?.takeIf { it >= 0.0 },
        )
    }

    private fun inFlow(el: Element) = css(el, "display") != "none" && css(el, "position") !in positioned

    private fun firstInFlow(parent: Element): Element? {
        for (index in 0 until parent.childNodeSize()) {
            when (val child = parent.childNode(index)) {
                is TextNode -> if (!child.isBlank()) return null
                is Element -> if (inFlow(child)) return child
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
        val font = pixels(css(el, "font-size"), Viewport.DEFAULT_FONT) ?: Viewport.DEFAULT_FONT
        val height = css(el, "line-height")
        val scale = height.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
        return (pixels(height, font) ?: font * (scale ?: 1.125)).coerceAtLeast(0.0)
    }

    // Bound the extra work of a single auto-sized subtree, including nested wrappers.
    private class BlockLookahead(var remaining: Int = 1024, var depth: Int = 0)

    private fun fitBlock(el: Element, box: Box, flow: Flow, lookahead: BlockLookahead?): Box {
        if (el.normalName() == "html" || el.normalName() == "body" || el.childNodeSize() == 0) return box
        val budget = lookahead ?: BlockLookahead()
        if (budget.depth >= 32 || el.childNodeSize() > budget.remaining || el.firstElementChild() == null) return box
        budget.remaining -= el.childNodeSize()
        budget.depth++
        // Use the ordinary flow so positions, collapsed margins and out-of-flow children
        // agree with later geometry reads. The parent's content origin is already final.
        val children = Flow(el)
        flows[el] = children
        for (child in children.siblings) boxes[child] = measure(child, box, children, budget)
        budget.depth--
        val extra = children.cursor - box.contentHeight
        if (extra <= 0.0) return box
        flow.cursor += extra
        return Box(box.x, box.y, box.width, box.height + extra, box.padding, box.border, box.fixed)
    }

    private fun automatic(el: Element, key: String) =
        !el.hasAttr(key) && css(el, key).let { it.isEmpty() || it == "auto" }

    private fun measure(el: Element, parent: Box, flow: Flow, lookahead: BlockLookahead? = null): Box {
        val display = css(el, "display")
        if (display == "none") return hidden
        val autoHeight = when (el.normalName()) {
            "html", "body" -> viewport.height
            "p", "li", "tr", "h1", "h2", "h3", "h4", "h5", "h6", "pre", "br", "dt", "dd" -> lineHeight(el)
            else -> 0.0
        }
        val canvas = el.elementIs("canvas", Parser.NAMESPACE_HTML)
        if (flow.flex == null && !flow.horizontal && flow.gap == 0.0 && !canvas &&
            !hasDeclarations(el) && !el.hasAttr("width") && !el.hasAttr("height")
        ) {
            val width = if (display == "block") parent.contentWidth else 0.0
            val block = flow.direction == Direction.Block && display == "block"
            val margin = if (block) {
                blockStart(el, 0.0, flow.previousBottom, width)
            } else {
                0.0
            }
            flow.previousBottom = 0.0
            val top = parent.contentTop + flow.cursor + margin
            flow.cursor += autoHeight + margin
            val box = Box(parent.contentLeft, top, width, autoHeight, fixed = parent.fixed)
            return if (block) fitBlock(el, box, flow, lookahead) else box
        }
        val position = css(el, "position")
        val fixed = position == "fixed"
        val container = if (fixed) viewport else parent
        val floating = fixed || position == "absolute"
        val track = if (floating) null else flow.trackWidth
        val available = track ?: container.contentWidth
        val availableHeight = flow.rowHeight?.takeIf { track != null } ?: container.contentHeight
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
            val main = flow.flex != null && !floating && (key == "width") == flow.horizontal
            val basis = if (main) length("flex-basis", reference) else null
            val value = basis ?: length(key, reference) ?: if (canvas) {
                el.attr(key).trimStart().removePrefix("+").takeWhile { it in '0'..'9' }.toIntOrNull()?.toDouble()
            } else {
                el.attr(key).toDoubleOrNull()?.takeIf(Double::isFinite)
            }
            if (value == null) return auto.coerceAtLeast(edges)
            return if (borderBox) value.coerceAtLeast(edges) else value.coerceAtLeast(0.0) + edges
        }
        val block = display == "block" || display == "flex" || display == "grid"
        val autoWidth = when {
            canvas -> 300.0 + horizontal
            block || track != null -> available - margin.horizontal
            else -> 0.0
        }
        val width = size("width", available, horizontal, autoWidth)
        val natural = when {
            canvas -> 150.0 + vertical
            track != null && flow.rowHeight != null -> flow.rowHeight - margin.vertical
            else -> autoHeight + vertical
        }
        val initial = size("height", availableHeight, vertical, natural)
        val height = if (display == "grid") {
            val grid = grid(el, width - horizontal, initial - vertical)
            flows[el] = grid
            if (track == null && automatic(el, "height") && grid.rowHeight != null && grid.columns != null) {
                val rows = (el.children.count(::inFlow) + grid.columns.size - 1) / grid.columns.size
                vertical + rows * grid.rowHeight + maxOf(0, rows - 1) * grid.lineGap
            } else initial
        } else initial
        val left = if (position == "static") 0.0 else length("left") ?: 0.0
        val top = if (position == "static") 0.0 else length("top", container.contentHeight) ?: 0.0
        if (flow.flex != null && !floating) {
            val key = if (flow.horizontal) "height" else "width"
            flow.flex.add(el, css(el, "flex-grow"), css(el, "align-self"), margin, !canvas && automatic(el, key))
        }
        val outerWidth = track ?: (width + margin.horizontal)
        val collapse = !floating && flow.direction == Direction.Block && block
        val start = if (collapse) blockStart(el, margin.top, flow.previousBottom, width - horizontal) else margin.top
        if (!floating) flow.previousBottom = if (collapse) margin.bottom else 0.0
        val outerHeight = height + start + margin.bottom
        if (!floating && (flow.wrap || track != null)) flow.place(outerWidth, outerHeight, available)
        val x = container.contentLeft + margin.left + left + if (!floating && flow.horizontal) flow.cursor else 0.0
        val y = container.contentTop + start + top + when {
            floating -> 0.0
            flow.horizontal -> flow.line
            else -> flow.cursor
        }
        if (!floating) flow.cursor += (if (flow.horizontal) outerWidth else outerHeight) + flow.gap
        val box = Box(x, y, width, height, padding, border, fixed || parent.fixed)
        return if (collapse && display == "block" && !canvas && el.childNodeSize() > 0 && automatic(el, "height")) {
            fitBlock(el, box, flow, lookahead)
        } else box
    }

    companion object {
        val hidden = Box(0.0, 0.0, 0.0, 0.0)

        private val rowDirections = setOf("", "row")
        private val positioned = setOf("fixed", "absolute")
        private val whitespace = Regex("""\s+""")

        private val responsive = Regex(
            """repeat\(\s*(auto-fit|auto-fill|[0-9]+)\s*,\s*minmax\(\s*([0-9.]+(?:px|%))\s*,\s*1fr\s*\)\s*\)""",
        )

        // Bound both parsing and expansion. Unsupported templates use the ordinary block flow.
        private fun gridColumns(template: String, width: Double, gap: Double, items: () -> Int): DoubleArray? {
            if (template.length !in 1..1024) return null
            responsive.matchEntire(template)?.let { match ->
                val (mode, min) = match.destructured
                val minimum = pixels(min, width)?.takeIf { it.isFinite() && it > 0.0 } ?: return null
                val capacity = ((width + gap) / (minimum + gap)).toInt().coerceAtLeast(1)
                val count = when (mode) {
                    "auto-fill" -> capacity
                    "auto-fit" -> minOf(capacity, items().coerceAtLeast(1))
                    else -> mode.toIntOrNull() ?: return null
                }
                if (count !in 1..64) return null
                val size = maxOf(minimum, (width - gap * (count - 1)) / count)
                return DoubleArray(count) { size }
            }
            val tracks = if (template.startsWith("repeat(") && template.endsWith(')')) {
                val args = template.substring(7, template.lastIndex)
                val count = args.substringBefore(',').trim().toIntOrNull()?.takeIf { it in 1..64 } ?: return null
                val track = args.substringAfter(',', "").trim()
                List(count) { track }
            } else {
                template.split(whitespace, limit = 65).takeIf { it.size <= 64 } ?: return null
            }
            // Temporarily store fractional weights as negative numbers so a track needs one slot.
            var free = width - gap * (tracks.size - 1)
            var weight = 0.0
            val sizes = DoubleArray(tracks.size)
            for ((i, track) in tracks.withIndex()) {
                if (track.endsWith("fr")) {
                    val share = track.dropLast(2).toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
                    weight += share
                    sizes[i] = -share
                } else {
                    val length = pixels(track, width)?.takeIf { it.isFinite() && it >= 0.0 } ?: return null
                    free -= length
                    sizes[i] = length
                }
            }
            val unit = maxOf(free, 0.0) / maxOf(weight, 1.0)
            for (i in sizes.indices) if (sizes[i] < 0) sizes[i] *= -unit
            return sizes
        }

        private fun pixels(value: String, reference: Double): Double? {
            fun amount(unit: String) = value.dropLast(unit.length).toDoubleOrNull()?.takeIf(Double::isFinite)
            return when {
                value == "0" -> 0.0
                value.endsWith("px") -> amount("px")
                value.endsWith("%") -> amount("%")?.times(reference / 100)
                value.endsWith("vw") -> amount("vw")?.times(Viewport.WIDTH / 100.0)
                value.endsWith("vh") -> amount("vh")?.times(Viewport.HEIGHT / 100.0)
                else -> null
            }
        }
    }
}
