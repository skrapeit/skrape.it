package it.skrape.script.host

import it.skrape.internal.parser.nodes.Element

/** Distribute positive free space once the base sizes of a single flex line are known. */
internal class FlexLine(
    private val row: Boolean,
    private val justify: String,
    private val align: String,
) {
    private class Item(
        val node: Element,
        val grow: Double,
        val alignment: String,
        val crossMargin: Double,
        val stretch: Boolean,
    )

    private val items = mutableListOf<Item>()

    fun add(node: Element, factor: String, self: String, margin: Insets, automatic: Boolean) {
        val grow = factor.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 } ?: 0.0
        val alignment = if (self.isEmpty() || self == "auto") align else self
        items.add(Item(node, grow, alignment, if (row) margin.vertical else margin.horizontal, automatic))
    }

    fun place(parent: Box, used: Double, boxes: MutableMap<Element, Box>, resized: (Element, Box) -> Unit) {
        if (items.isEmpty()) return
        val main = if (row) parent.contentWidth else parent.contentHeight
        val cross = if (row) parent.contentHeight else parent.contentWidth
        val free = (main - used).coerceAtLeast(0.0)
        val total = items.sumOf { it.grow }
        val unit = free / maxOf(1.0, total)
        val rest = free * (1.0 - minOf(total, 1.0))
        val spacing = when (justify) {
            "space-between" -> if (items.size > 1) rest / (items.size - 1) else 0.0
            "space-around" -> rest / items.size
            "space-evenly" -> rest / (items.size + 1)
            else -> 0.0
        }
        var offset = when (justify) {
            "space-around" -> spacing / 2
            "space-evenly" -> spacing
            else -> shift(justify, rest)
        }
        for (item in items) {
            val box = boxes.getValue(item.node)
            val growth = item.grow * unit
            val space = if (cross > 0) cross - item.crossMargin - (if (row) box.height else box.width) else 0.0
            val across = shift(item.alignment, space)
            val stretch = if (item.stretch && item.alignment == "stretch") maxOf(0.0, space) else 0.0
            if (offset != 0.0 || across != 0.0 || growth != 0.0 || stretch != 0.0) {
                val placed = if (row) {
                    box.move(offset, across, growth, stretch)
                } else {
                    box.move(across, offset, stretch, growth)
                }
                boxes[item.node] = placed
                if (growth != 0.0 || stretch != 0.0) resized(item.node, placed)
            }
            offset += growth + spacing
        }
    }

    private fun Box.move(dx: Double, dy: Double, dw: Double, dh: Double) =
        Box(x + dx, y + dy, width + dw, height + dh, padding, border, fixed)

    private fun shift(alignment: String, space: Double) = when (alignment) {
        "center" -> space / 2
        "end", "flex-end", "self-end" -> space
        else -> 0.0
    }
}
