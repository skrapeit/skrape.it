package it.skrape.conformance

import it.skrape.internal.parser.*
import it.skrape.internal.parser.nodes.Element

private val block = Regex("""\n\n(?=#(?:description|data)\n)""")
private val marker = Regex("""(?:^|\n)#([a-z-]+)(?=\n|$)""")
private val position = Regex("""\((\d+):(\d+)(?:-(\d+):(\d+))?\) (\S+)""")
private val labels = listOf(
    "description", "data", "errors", "new-errors", "document-fragment", "script-off", "script-on", "document",
)

internal fun treeCases(name: String, data: String): List<TreeCase> {
    check(data.endsWith('\n'))
    val cases = data.removeSuffix("\n").removeSuffix("\n").split(block)
    check(cases.size == data.lineSequence().count { it == "#data" })
    check(cases.size == data.lineSequence().count { it == "#document" })
    return cases.mapIndexed { index, text ->
        val marks = marker.findAll(text).toList()
        val keys = marks.map { it.groupValues[1] }
        check(keys == labels.filter { it in keys } && keys.containsAll(listOf("data", "errors", "document")))
        val sections = marks.mapIndexed { i, match ->
            val end = marks.getOrNull(i + 1)?.range?.first ?: text.length
            keys[i] to text.substring(match.range.last + 1, end).removePrefix("\n")
        }.toMap()
        TreeCase("$name:${index + 1}", sections)
    }
}

internal class TreeCase(val id: String, private val fields: Map<String, String>) {
    val input = fields.getValue("data")
    val mode = fields.keys.singleOrNull { it.startsWith("script-") }?.removePrefix("script-") ?: "both"
    private val expected = fields.getValue("document")

    init {
        check(expected.startsWith("| "))
        check(fields.keys.count { it.startsWith("script-") } <= 1)
        check(fields["script-on"].isNullOrEmpty() && fields["script-off"].isNullOrEmpty())
    }

    fun verify(scripting: Boolean, host: Boolean = false) {
        val parser = Parser.htmlParser().apply {
            scriptingEnabled = scripting
            if (host) scriptHandler = ::runFixtureScript
        }
        compare(id, expected, parse(parser))
        if (host) return
        parser.errorLimit = ERROR_LIMIT
        compare("$id with diagnostics", expected, parse(parser))
        val errors = fields["new-errors"].orEmpty()
        if (errors.isNotEmpty()) compare("$id errors", errors.split('\n').map(::parseError), parser.errors)
    }

    private fun parse(parser: Parser): String {
        val context = fields["document-fragment"]
        val nodes = if (context == null) {
            parser.parseInput(input, "").childNodes
        } else {
            val namespace = when (context.substringBefore(' ', "")) {
                "" -> Parser.NAMESPACE_HTML
                "svg" -> Parser.NAMESPACE_SVG
                "math" -> Parser.NAMESPACE_MATHML
                else -> error("Invalid context $context")
            }
            parser.parseFragmentInput(input, Element(Tag(context.substringAfter(' '), namespace), ""), "")
        }
        return TreeProjection().render(nodes)
    }
}

private fun parseError(input: String): HtmlParseError {
    val (line, column, endLine, endColumn, code) = checkNotNull(position.matchEntire(input)).destructured
    return HtmlParseError(code, line.toInt(), column.toInt(), endLine.ifEmpty { line }.toInt(),
        endColumn.ifEmpty { column }.toInt())
}
