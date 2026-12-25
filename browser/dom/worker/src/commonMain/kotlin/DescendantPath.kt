package it.skrape.script.host

import it.skrape.internal.parser.nodes.*

/** XPath descendant steps. Attribute names and values are data, never CSS selector fragments. */
internal class DescendantPath private constructor(
    private val tag: String,
    private val predicate: (Element) -> Boolean,
) {
    fun select(root: Element): Sequence<Element> = root.stream().filter {
        it !== root && (tag == "*" || tag == it.normalName()) && predicate(it)
    }

    companion object {
        private val step = Regex("""\.?//(\*|[A-Za-z_][\w-]*)(?:\[([\s\S]+)\])?""")
        private val attribute = Regex("""@([A-Za-z_][\w-]*)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'))?""")
        private val prefix = Regex("""starts-with\(\s*name\(\s*\)\s*,\s*(?:"([^"]*)"|'([^']*)')\s*\)""")
        private val disjunction = Regex("""\s+or\s+""")

        fun compile(source: String): DescendantPath? {
            if (source.length > 2048) return null
            val match = step.matchEntire(source.trim()) ?: return null
            val tag = match.groupValues[1]
            val test = match.groups[2]?.value?.trim() ?: return DescendantPath(tag) { true }
            attribute.matchEntire(test)?.let { condition ->
                val name = condition.groupValues[1]
                val value = condition.groups[2]?.value ?: condition.groups[3]?.value
                return DescendantPath(tag) { it.hasAttr(name) && (value == null || it.attr(name) == value) }
            }
            if (!test.startsWith("@*[") || !test.endsWith(']')) return null
            val names = test.substring(3, test.lastIndex).trim()
            val prefixes = buildList {
                var cursor = 0
                while (true) {
                    if (size >= 16) return null
                    val term = prefix.matchAt(names, cursor) ?: return null
                    add(term.groups[1]?.value ?: term.groupValues[2])
                    cursor = term.range.last + 1
                    if (cursor == names.length) break
                    cursor = (disjunction.matchAt(names, cursor) ?: return null).range.last + 1
                }
            }
            return DescendantPath(tag) { element ->
                element.attributes?.any { attr -> prefixes.any { attr.key.startsWith(it) } } == true
            }
        }
    }
}
