@file:MustUseReturnValues

package it.skrape.markdown

import it.skrape.selects.DocElement
import it.skrape.selects.DomTreeElement
import it.skrape.selects.forEachChildNode

private const val MAX_LENGTH = 1_000_000
private const val MAX_DEPTH = 64
private val omitted = setOf("head", "nav", "script", "style", "noscript", "template", "iframe", "svg")
private val blocks = setOf(
    "address", "article", "aside", "div", "figure", "figcaption", "footer", "header", "main",
    "p", "section", "tr", "dl", "dt", "dd",
)
private val headings = setOf("h1", "h2", "h3", "h4", "h5", "h6")
private val lists = setOf("ul", "ol")
private val markers = mapOf("em" to "*", "i" to "*", "strong" to "**", "b" to "**", "code" to "`")

/**
 * Convert a parsed document or selected element to Markdown, without loading linked resources.
 * By default [includeLinks] and [includeImages] preserve HTTP(S) destinations resolved against the
 * document base. Disabling links keeps their labels. Disabling images drops them including alt text.
 * Skips `head`, `nav`, `script`, `style`, `template`, `noscript`, `iframe`, `svg` and elements with
 * the `hidden` attribute. Other unsupported tags are unwrapped. Sanitize rendered HTML separately.
 *
 * @throws IllegalArgumentException if [maxLength] is outside 1..1,000,000 (the default maximum),
 * the output exceeds that many UTF-16 code units or the traversal exceeds 64 nested elements.
 */
public fun DomTreeElement.toMarkdown(
    includeLinks: Boolean = true,
    includeImages: Boolean = true,
    maxLength: Int = MAX_LENGTH,
): String {
    require(maxLength in 1..MAX_LENGTH) { "maxLength must be in 1..$MAX_LENGTH" }
    return MarkdownWriter(includeLinks, includeImages, maxLength).render(this)
}

private class MarkdownWriter(
    private val links: Boolean,
    private val images: Boolean,
    private val limit: Int,
) {
    fun render(root: DomTreeElement): String {
        val output = MarkdownOutput(limit)
        if (root is DocElement) {
            val siblings = Siblings(output, 1)
            siblings.element(root)
            siblings.finish()
        } else {
            output.children(root, 0)
        }
        return output.toString()
    }

    private fun MarkdownOutput.children(parent: DomTreeElement, depth: Int) {
        val siblings = Siblings(this, depth + 1, parent is DocElement && parent.tagName == "li")
        parent.forEachChildNode(siblings::text, siblings::element)
        siblings.finish()
    }

    // Consecutive runs of the same style need a single pair of delimiters. In particular,
    // closing and reopening inline code would put the intervening backticks in the text.
    private inner class Siblings(
        private val output: MarkdownOutput,
        private val depth: Int,
        private val inListItem: Boolean = false,
    ) {
        private var pending: InlineRun? = null

        fun text(value: String) {
            finish()
            output.text(value)
        }

        fun element(node: DocElement) {
            if (node.skip(depth)) return
            val marker = markers[node.tagName]
            if (marker != pending?.marker) finish()
            if (marker == null) {
                output.element(node, depth, inListItem)
            } else {
                val run = pending ?: InlineRun(marker, MarkdownOutput(limit)).also { pending = it }
                if (marker == "`") run.body.rawChildren(node, depth) else run.body.children(node, depth)
            }
        }

        fun finish() {
            val run = pending ?: return
            if (run.marker == "`") output.code(run.body.toString(), fenced = false)
            else output.marked(run.body, run.marker)
            pending = null
        }
    }

    private class InlineRun(val marker: String, val body: MarkdownOutput)

    private fun MarkdownOutput.element(node: DocElement, depth: Int, inListItem: Boolean) {
        when (val tag = node.tagName) {
            in blocks -> block { children(node, depth) }
            in headings -> block {
                literal("#".repeat(tag.last().digitToInt()))
                space()
                children(node, depth)
            }
            in lists -> if (inListItem) {
                // Only an ordered list starting at one can interrupt a paragraph.
                if (tag == "ol") paragraph() else line()
                list(node, depth)
                line()
            } else {
                block { list(node, depth) }
            }
            "blockquote" -> block { quote(node, depth) }
            "pre" -> block {
                val body = MarkdownOutput(limit).apply { rawChildren(node, depth) }
                code(body.toString(), fenced = true)
            }
            "br" -> hardBreak()
            "hr" -> block { literal("---") }
            "td", "th" -> {
                space()
                children(node, depth)
                space()
            }
            else -> inline(node, depth)
        }
    }

    private fun MarkdownOutput.block(write: () -> Unit) {
        paragraph()
        write()
        paragraph()
    }

    private fun MarkdownOutput.inline(node: DocElement, depth: Int) {
        when (node.tagName) {
            "a" -> {
                val url = if (links) node.webUrl("href") else null
                if (url == null) children(node, depth) else marked(renderChildren(node, depth), "[", url)
            }
            "img" -> if (images) {
                val alt = node.attribute("alt").orEmpty()
                val url = node.webUrl("src")
                if (url == null) {
                    text(alt)
                } else {
                    literal("![")
                    text(alt.trim())
                    destination(url)
                }
            }
            else -> children(node, depth)
        }
    }

    private fun renderChildren(node: DocElement, depth: Int): MarkdownOutput =
        MarkdownOutput(limit).apply { children(node, depth) }

    private fun MarkdownOutput.marked(body: MarkdownOutput, marker: String, url: String? = null) {
        if (body.leadingSpace) space()
        if (body.length > 0) {
            literal(marker, startsLink = url != null)
            literal(if (url == null) body.toString() else body.linkLabel())
            if (url == null) literal(marker) else destination(url)
        }
        if (body.trailingSpace) space()
    }

    private fun MarkdownOutput.quote(node: DocElement, depth: Int) {
        val body = renderChildren(node, depth)
        for (part in body.toString().lineSequence()) {
            line()
            literal(if (part.isEmpty()) ">" else "> ")
            literal(part)
        }
    }

    private fun MarkdownOutput.list(node: DocElement, depth: Int) {
        val ordered = node.tagName == "ol"
        var number = node.attribute("start")?.toIntOrNull()?.takeIf { it in 0..999_999_999 } ?: 1
        node.forEachChildNode({}) { item ->
            if (item.tagName == "li" && !item.skip(depth + 1)) {
                val marker = if (ordered) (number++).toString() + ". " else "- "
                val body = renderChildren(item, depth + 1)
                line()
                literal(marker)
                body.toString().lineSequence().forEachIndexed { index, part ->
                    if (index > 0) {
                        literal("\n")
                        if (part.isNotEmpty()) literal(" ".repeat(marker.length))
                    }
                    literal(part)
                }
            }
        }
    }

    private fun MarkdownOutput.code(content: String, fenced: Boolean) {
        if (content.isEmpty()) return
        val ticks = "`".repeat(maxOf(if (fenced) 3 else 1, longestBacktickRun(content) + 1))
        literal(ticks)
        if (fenced) {
            literal("\n")
            literal(content)
            if (!content.endsWith('\n')) literal("\n")
        } else {
            val pad = content.startsWith('`') || content.endsWith('`') ||
                (content.startsWith(' ') && content.endsWith(' ') && content.isNotBlank())
            if (pad) literal(" ")
            literal(content.replace('\n', ' '))
            if (pad) literal(" ")
        }
        literal(ticks)
    }

    private fun MarkdownOutput.rawChildren(node: DocElement, depth: Int) {
        node.forEachChildNode({ literal(it) }) { child ->
            if (!child.skip(depth + 1)) {
                if (child.tagName == "br") literal("\n") else rawChildren(child, depth + 1)
            }
        }
    }
}

// A blank line ends a CommonMark link. Keep the text of block-level labels on one line.
private fun MarkdownOutput.linkLabel(): String = toString().lineSequence()
    .map { it.trimStart('#').trim() }
    .filter { it.isNotEmpty() }
    .joinToString(" ")

private fun DocElement.skip(depth: Int): Boolean {
    require(depth <= MAX_DEPTH) { "Markdown nesting exceeds $MAX_DEPTH elements" }
    return tagName in omitted || hasAttribute("hidden")
}

private fun longestBacktickRun(content: String): Int {
    var count = 0
    var longest = 0
    for (c in content) {
        count = if (c == '`') count + 1 else 0
        longest = maxOf(longest, count)
    }
    return longest
}

private fun DocElement.webUrl(key: String): String? {
    if (attribute(key).isNullOrBlank()) return null
    val url = absoluteUrl(key)
    val web = url.startsWith("https://", true) || url.startsWith("http://", true)
    val authority = url.substringAfter("://").takeWhile { it !in "/?#" }
    val validHost = authority.isNotEmpty() && authority.none { it.isWhitespace() || it in "<>\"" }
    return url.takeIf { web && validHost && it.none { c -> c.isISOControl() || c == '\\' } }
}
