package it.skrape.script.host

import it.skrape.internal.dom.SelectorParseException
import it.skrape.internal.dom.classTokens
import it.skrape.internal.parser.ParseSettings
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.select.Evaluator
import it.skrape.internal.parser.select.QueryParser

/** Created on the first style or geometry read. Reuse compiled rules while their sources stay unchanged. */
internal class DocumentStyles(
    private val document: Document,
    private val sheets: Map<Element, String>,
    private val policy: PagePolicy? = null,
) {
    private var sources = emptyList<String>()
    private var usesId = false
    private var usesClass = false
    private var usesAttributes = false
    private var rules = emptyList<Rule>()
    private var sheetsDirty = true
    private var matchedPseudo = false
    private val inlineSheets = mutableMapOf<Element, InlineSheet>()
    private val cascade = mutableMapOf<Element, Map<String, String>>()
    private val fontSizes = mutableMapOf<Element, FontSize>()
    private val layout = BoxLayout(::get, ::hasDeclarations)

    // A framework may update focus and ARIA attributes between every measurement.
    // Only invalidate geometry when the attribute can affect a box or a selector.
    fun attributeChanged(element: Element, name: String) {
        if (element.normalName() == "style" || element.normalName() == "link") {
            invalidate()
            return
        }
        val affectsLayout = when (name) {
            "style", "hidden", "width", "height" -> true
            "id" -> usesId
            "class" -> usesClass
            else -> false
        }
        if (affectsLayout || usesAttributes) invalidate(sheetsChanged = false)
    }

    fun invalidate(sheetsChanged: Boolean = true) {
        if (sheetsChanged) sheetsDirty = true
        if (cascade.isEmpty() && !matchedPseudo) return
        matchedPseudo = false
        cascade.clear()
        fontSizes.clear()
        rules.forEach { it.selector.reset() }
        layout.clear()
    }

    fun box(element: Element): Box = layout.box(element)

    fun inlineSheet(element: Element): InlineSheet {
        require(element.normalName() == "style")
        val source = element.textContent
        return inlineSheets[element]?.takeIf { it.source == source }
            ?: InlineSheet(source).also { inlineSheets[element] = it }
    }

    fun styleTextChanged(element: Element) {
        inlineSheets.remove(element)
        invalidate()
    }

    fun scrollHeight(element: Element): Double = layout.scrollHeight(element)

    fun computed(element: Element, property: String, pseudo: String = ""): String {
        if (pseudo.isNotEmpty()) {
            matchedPseudo = true
            val value = declarationsFor(element, pseudo)[property]
            return when {
                value != null -> value
                property == "content" -> "none"
                property in inheritedProperties || property.startsWith("--") -> get(element, property)
                else -> ""
            }
        }
        val value = get(element, property)
        if (property == "line-height") {
            val ratio = value.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0.0 }
            if (ratio != null) return cssPixels(fontSize(element) * ratio)
        }
        if ((property != "width" && property != "height") || value.endsWith("px")) return value
        val box = box(element)
        if (box === BoxLayout.hidden) return value
        val borderBox = get(element, "box-sizing") == "border-box"
        val pixels = when (property) {
            "width" -> if (borderBox) box.width else box.contentWidth
            else -> if (borderBox) box.height else box.contentHeight
        }
        return cssPixels(pixels)
    }

    private fun cssPixels(value: Double): String = value.toString().removeSuffix(".0") + "px"

    operator fun get(element: Element, property: String): String {
        if (property == "font-size") return cssPixels(fontSize(element))
        val value = resolve(element, property, 0)
        if (property.startsWith("--") || !value.endsWith("em")) return value
        return fontLength(value, fontSize(element))?.let(::cssPixels) ?: value
    }

    private fun fontLength(value: String, em: Double): Double? {
        fun amount(length: Int, scale: Double) =
            value.dropLast(length).toDoubleOrNull()?.times(scale)?.takeIf(Double::isFinite)
        return when {
            value.endsWith("rem") -> amount(3, fontSizes[document.children.firstOrNull()]?.px ?: Viewport.DEFAULT_FONT)
            value.endsWith("em") -> amount(2, em)
            value.endsWith('%') -> amount(1, em / 100)
            value.endsWith("px") -> amount(2, 1.0)
            value == "0" -> 0.0
            else -> null
        }
    }

    // Resolve each relative size once, at the element that declares it. Walk deep trees iteratively.
    private fun fontSize(element: Element): Double {
        fontSizes[element]?.let { return it.px }
        val path = ArrayDeque<Element>()
        var node = element
        while (node !is Document && node !in fontSizes) {
            path.addFirst(node)
            node = node.parentRef ?: break
        }
        var size = fontSizes[node] ?: FontSize(Viewport.DEFAULT_FONT, Viewport.DEFAULT_FONT)
        for (child in path) {
            val declarations = declarationsOf(child)
            val raw = declarations["font-size"]
            val value = if (raw?.startsWith("var(") == true) resolve(child, "font-size", 0) else raw
            val family = declarations["font-family"]
            size = deriveFont(size, value, family)
            fontSizes[child] = size
        }
        return size.px
    }

    // Only sizes derived from the browser default scale when switching to a fixed-width family.
    private class FontSize(val px: Double, val basis: Double?)

    private fun deriveFont(parent: FontSize, value: String?, family: String?): FontSize {
        val basis = when (family?.substringBefore(',')?.trim()) {
            null, "inherit", "unset" -> parent.basis
            "monospace" -> 13.0
            else -> Viewport.DEFAULT_FONT
        }
        val em = if (parent.basis == null || basis == null) parent.px else parent.px * basis / parent.basis
        val relative = if (parent.basis == null) null else basis
        return when (value) {
            null, "inherit", "unset" -> if (em == parent.px) parent else FontSize(em, relative)
            "initial", "medium" -> FontSize(basis ?: Viewport.DEFAULT_FONT, basis ?: Viewport.DEFAULT_FONT)
            else -> {
                val pixels = fontLength(value, em)?.takeIf { it >= 0.0 } ?: return parent
                val fixed = value.endsWith("px") || value.endsWith("rem") || value == "0"
                FontSize(pixels.coerceAtMost(1_000_000.0), if (fixed) null else relative)
            }
        }
    }

    private fun declarationsOf(element: Element) = cascade.getOrPut(element) { declarationsFor(element) }

    private fun hasDeclarations(element: Element): Boolean =
        declarationsOf(element).isNotEmpty()

    private fun resolve(element: Element, property: String, depth: Int): String {
        if (depth > 16) return ""
        val inherited = property.startsWith("--") || property in inheritedProperties
        var node = element
        while (true) {
            val value = declarationsOf(node)[property]
            if (value == "initial") break
            if (value != null && value != "inherit" && value != "unset") {
                val resolved = if (value.startsWith("var(")) {
                    val variable = variableReference.matchEntire(value) ?: return ""
                    val (name, fallback) = variable.destructured
                    resolve(node, name, depth + 1).ifEmpty { fallback.trim() }
                } else {
                    value
                }
                if (property == "line-height") {
                    return fontLength(resolved, fontSize(node))?.let(::cssPixels) ?: resolved
                }
                return resolved
            }
            if (!inherited && value != "inherit") break
            node = node.parentRef?.takeUnless { it is Document } ?: break
        }
        return when (property) {
            "display" -> when {
                element.hasAttr("hidden") || element.normalName() in hiddenTags -> "none"
                element.normalName() in blocks -> "block"
                else -> "inline"
            }
            "visibility" -> "visible"
            "position" -> "static"
            "box-sizing" -> "content-box"
            "opacity" -> "1"
            "font-size" -> "16px"
            "color-scheme" -> "normal"
            "background-color" -> "rgba(0, 0, 0, 0)"
            "color" -> "rgb(0, 0, 0)"
            else -> ""
        }
    }

    private fun declarationsFor(element: Element, pseudo: String = ""): Map<String, String> {
        if (sheetsDirty) refreshRules()
        val inline = if (pseudo.isEmpty()) {
            element.attr("style").takeIf { it.isEmpty() || policy?.inline(element, it, true) != false }.orEmpty()
        } else {
            ""
        }
        val defaults = if (pseudo.isEmpty()) defaultStyles[element.normalName()].orEmpty() else emptyMap()
        if (rules.isEmpty() && inline.isEmpty()) return defaults
        val values = defaults.toMutableMap()
        val important = mutableSetOf<String>()
        fun apply(declaration: Declaration) {
            val (key, value, priority) = declaration
            if (priority) important.add(key) else if (key in important) return
            values[key] = value
        }
        // Avoid rescanning the same class attribute for hundreds of unrelated selectors.
        // Keep the evaluator authoritative for matching, ordering and non-ASCII case folding.
        val classes = if (!usesClass || rules.size < 32) null else candidateClasses(element.attr("class"))
        for (rule in rules) {
            if (rule.pseudo != pseudo) continue
            if (classes != null && rule.requiredClass != null && rule.requiredClass !in classes) continue
            if (rule.selector.matches(document, element)) rule.declarations.forEach(::apply)
        }
        if (inline.isNotEmpty()) declarations(inline.take(64 * 1024)).forEach(::apply)
        return values
    }

    private fun refreshRules() {
        val current = mutableListOf<String>()
        var remaining = MAX_STYLE_LENGTH
        for (element in document.stream()) {
            val css = when (element.normalName()) {
                "style" -> {
                    val source = element.textContent
                    if (policy?.inline(element, source) == false) continue
                    inlineSheets[element]?.takeIf { it.source == source }?.css ?: source
                }
                "link" -> sheets[element] ?: continue
                else -> continue
            }
            if (element.hasAttr("disabled") || !Viewport.matches(element.attr("media"))) continue
            if (element.attr("type").ifBlank { "text/css" }.lowercase() != "text/css") continue
            remaining -= css.length
            if (remaining < 0) break
            if (css.isNotBlank()) current.add(css)
        }
        sheetsDirty = false
        if (sources == current) return
        sources = current
        usesId = current.any { '#' in it }
        usesClass = current.any { '.' in it }
        usesAttributes = current.any { '[' in it }
        rules = buildList {
            for (css in current) {
                if (size >= MAX_RULES) break
                parseRules(css, this)
            }
        }.sortedBy(Rule::specificity)
    }

    private companion object {
        val inheritedProperties = setOf(
            "color", "visibility", "font-size", "font-weight", "font-family", "font-style", "line-height", "text-align",
        )
        val hiddenTags = setOf("head", "style", "script", "template", "link", "meta", "title", "base")
        val blocks = setOf(
            "html", "body", "main", "div", "p", "article", "aside", "section", "header", "footer", "nav", "form",
            "h1", "h2", "h3", "h4", "h5", "h6", "pre", "blockquote", "ul", "ol", "li", "hr", "figure",
        )
    }
}

private data class Declaration(val key: String, val value: String, val important: Boolean)
private class Rule(
    val selector: Evaluator,
    val specificity: Int,
    val pseudo: String,
    val requiredClass: String?,
    val declarations: List<Declaration>,
)

private fun candidateClasses(value: String): Set<String>? = when {
    value.isEmpty() -> emptySet()
    value.length > 4096 || value.any { it.code > 127 } -> null
    else -> classTokens(value.lowercase())
}

private const val MAX_STYLE_LENGTH = 512 * 1024
private const val MAX_RULES = 2048
private const val MAX_DECLARATIONS = 2048

// Restrict this grammar to simple CSS selectors and combinators. In particular, never
// interpret a page's CSS as a parser-specific regex or text query.
private val selectorToken = Regex("""[.#]?[\w-]+|\[[\w-]+(?:=(?:[\w-]+|"[^"]*"|'[^']*'))?\]|:(?:root|first-child|last-child)\b|[\s*>+~]""")

private fun parseRule(source: String, declarations: List<Declaration>): Rule? {
    if (source.length !in 1..256) return null
    val pseudo = when {
        source.endsWith(":after", ignoreCase = true) -> "after"
        source.endsWith(":before", ignoreCase = true) -> "before"
        else -> ""
    }
    val selector = if (pseudo.isEmpty()) source else {
        source.dropLast(pseudo.length + 1).removeSuffix(":").ifEmpty { "*" }
    }
    var index = 0
    var score = 0
    var requiredClass: String? = null
    while (index < selector.length) {
        val token = selectorToken.matchAt(selector, index) ?: return null
        // Only a class in the rightmost compound must be present on this element.
        val first = selector[index]
        when {
            first == '.' -> requiredClass = token.value.takeIf { it.all { c -> c.code < 128 } }?.drop(1)?.lowercase()
            first.isWhitespace() || first in ">+~" -> requiredClass = null
        }
        score += when (first) {
            '#' -> 1 shl 18
            '.', '[', ':' -> 1 shl 9
            else -> if (first.isLetter()) 1 else 0
        }
        index = token.range.last + 1
    }
    return try {
        Rule(QueryParser.parse(selector, ParseSettings.htmlDefault), score, pseudo, requiredClass, declarations)
    } catch (_: SelectorParseException) {
        null
    }
}

// CSSOM edits change the sheet without adding text nodes to the serialized document.
internal class InlineSheet(val source: String) {
    private val entries = mutableListOf<String>()
    private var length = 0
    val rules: List<String> get() = entries
    private var serialized: String? = source
    val css: String get() = serialized ?: entries.joinToString("\n").also { serialized = it }

    init {
        require(source.length <= MAX_STYLE_LENGTH)
        forEachBlock(source) { selector, body ->
            if (entries.size < MAX_RULES) {
                val rule = "$selector{$body}"
                entries.add(rule)
                length += rule.length
            }
        }
    }

    fun edit(index: Int, rule: String?): String? {
        if (index !in 0..entries.size || (rule == null && index == entries.size)) return "IndexSizeError"
        if (rule == null) {
            length -= entries.removeAt(index).length
        } else {
            if (entries.size >= MAX_RULES || length + rule.length > MAX_STYLE_LENGTH) return "QuotaExceededError"
            var blocks = 0
            forEachBlock(rule) { selector, _ -> if (selector.isNotEmpty()) blocks++ }
            if (blocks != 1 || !rule.trimEnd().endsWith('}') || '\u0000' in rule) return "SyntaxError"
            entries.add(index, rule)
            length += rule.length
        }
        serialized = null
        return null
    }
}

private inline fun forEachBlock(source: String, visit: (String, String) -> Unit) {
    val css = stripComments(source)
    var start = 0
    var selector = ""
    var depth = 0
    scanCss(css) { index, char ->
        when (char) {
            ';' -> if (depth == 0) start = index + 1
            '{' -> if (depth++ == 0) {
                selector = css.substring(start, index).trim()
                start = index + 1
            }
            '}' -> if (depth > 0 && --depth == 0) {
                val body = css.substring(start, index)
                start = index + 1
                visit(selector, body)
            }
        }
    }
}

private fun parseRules(source: String, rules: MutableList<Rule>, nesting: Int = 0) {
    forEachBlock(source) { selector, body ->
        if (selector.length > 4096) return@forEachBlock
        if (selector.startsWith('@')) {
            if (nesting < 4 && selector.startsWith("@media ", ignoreCase = true) && Viewport.matches(selector.drop(7))) {
                parseRules(body, rules, nesting + 1)
            }
            return@forEachBlock
        }
        if ('{' in body) return@forEachBlock
        val declarations = declarations(body)
        if (declarations.isEmpty()) return@forEachBlock
        for (part in selector.splitToSequence(',')) {
            if (rules.size >= MAX_RULES) return
            parseRule(part.trim(), declarations)?.let(rules::add)
        }
    }
}

private fun stripComments(source: String): String {
    if ("/*" !in source) return source
    return buildString {
        var start = 0
        while (true) {
            val opening = source.indexOf("/*", start)
            if (opening < 0) {
                append(source, start, source.length)
                return@buildString
            }
            append(source, start, opening)
            val closing = source.indexOf("*/", opening + 2)
            if (closing < 0) return@buildString
            start = closing + 2
        }
    }
}

private val spaces = Regex("""\s+""")
private val sides = listOf("top", "right", "bottom", "left")

private inline fun forEachDeclaration(css: String, visit: (String, String) -> Unit) {
    var start = 0
    scanCss(css) { end, char ->
        if (char != ';') return@scanCss
        val part = css.substring(start, end)
        start = end + 1
        val colon = part.indexOf(':')
        if (colon < 1) return@scanCss
        val property = part.take(colon).trim()
        if (property.isEmpty()) return@scanCss
        val raw = part.substring(colon + 1).trim()
        if (raw.isNotEmpty()) visit(property.cssName(), raw)
    }
}

private fun String.cssName() = if (startsWith("--")) this else lowercase()

// CSSOM keeps the original shorthand. Only the cascade expands it into physical sides.
internal fun inlineProperty(css: String, name: String): String {
    val key = name.cssName()
    var result = ""
    forEachDeclaration(css) { property, value -> if (property == key) result = value }
    return result
}

// null skips the attribute mutation. An empty string removes the final declaration.
internal fun editStyle(css: String, name: String, value: String): String? {
    if (rejectsNegativeSize(name, value)) return null
    val replace = name == "css-text"
    val properties = mutableMapOf<String, String>()
    forEachDeclaration(if (replace) value else css) { key, text ->
        // Never replace a long attribute with just the prefix the layout engine understands.
        if (properties.size >= MAX_DECLARATIONS && key !in properties) return null
        properties[key] = text
    }
    if (!replace) {
        val key = name.cssName()
        val previous = if (value.isEmpty()) properties.remove(key) else properties.put(key, value)
        if (previous.orEmpty() == value || properties.size > MAX_DECLARATIONS) return null
    }
    return properties.entries.joinToString(" ") { (key, text) -> "$key: $text;" }
}

private fun declarations(css: String): List<Declaration> = buildList {
    forEachDeclaration(css) { name, raw ->
        val key = when (name) {
            "margin-block-start" -> "margin-top"
            "margin-block-end" -> "margin-bottom"
            "padding-block-start" -> "padding-top"
            "padding-block-end" -> "padding-bottom"
            else -> name
        }
        val important = raw.endsWith("!important", ignoreCase = true)
        val value = if (important) raw.dropLast("!important".length).trimEnd() else raw
        if (value.isEmpty()) return@forEachDeclaration
        if (size >= MAX_DECLARATIONS) return@buildList
        add(Declaration(key, value, important))
        if (key == "flex") {
            val parts = value.split(spaces, limit = 4)
            val grow = when (value) {
                "auto" -> "1"
                "none", "initial" -> "0"
                else -> parts.first().takeIf { it.toDoubleOrNull()?.let { n -> n.isFinite() && n >= 0 } == true }
                    ?: return@forEachDeclaration
            }
            val basis = when {
                value == "auto" || value == "none" || value == "initial" -> "auto"
                parts.size == 3 || parts.size == 2 && parts.last().toDoubleOrNull() == null -> parts.last()
                parts.size <= 2 -> "0%"
                else -> return@forEachDeclaration
            }
            add(Declaration("flex-grow", grow, important))
            add(Declaration("flex-basis", basis, important))
        }
        if (key == "margin-block" || key == "padding-block") {
            val prefix = key.substringBefore('-')
            val parts = value.split(spaces, limit = 3)
            if (parts.size > 2) return@forEachDeclaration
            add(Declaration("$prefix-top", parts.first(), important))
            add(Declaration("$prefix-bottom", parts.last(), important))
        }
        if (key == "margin" || key == "padding" || key == "border-width" || key == "border") {
            val parts = value.split(spaces, limit = 5)
            if (parts.size > 4) return@forEachDeclaration
            val border = key.startsWith("border")
            val widths = if (key == "border") listOf(parts.first()) else parts
            val top = widths[0]
            val right = widths.getOrElse(1) { top }
            val bottom = widths.getOrElse(2) { top }
            val left = widths.getOrElse(3) { right }
            listOf(top, right, bottom, left).forEachIndexed { index, size ->
                val side = sides[index]
                add(Declaration(if (border) "border-$side-width" else "$key-$side", size, important))
            }
        }
    }
}

// Ignore delimiters in quoted strings and functions, e.g. a data URL with semicolons.
private inline fun scanCss(css: String, visit: (Int, Char) -> Unit) {
    var quote: Char? = null
    var escaped = false
    var parentheses = 0
    css.forEachIndexed { index, char ->
        when {
            escaped -> escaped = false
            char == '\\' -> escaped = true
            quote != null -> if (char == quote) quote = null
            char == '"' || char == '\'' -> quote = char
            char == '(' -> parentheses++
            char == ')' && parentheses > 0 -> parentheses--
            parentheses == 0 -> visit(index, char)
        }
    }
    visit(css.length, ';')
}
