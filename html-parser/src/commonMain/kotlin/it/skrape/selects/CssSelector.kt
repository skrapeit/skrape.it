package it.skrape.selects

import it.skrape.SkrapeItDsl
import it.skrape.internal.dom.escapeCssIdentifier
import it.skrape.internal.dom.isClassSeparator

@Suppress("TooManyFunctions")
@SkrapeItDsl
public class CssSelector internal constructor(
    public var rawCssSelector: String = "",
    public var withId: String? = null,
    private val doc: CssSelectable,
) : CssSelectable() {
    private val classes = mutableListOf<String>()
    private val attributeKeys = mutableListOf<String>()
    private val attributes = mutableListOf<Pair<String, String>>()

    /** Require every class. Pass one token per argument. Repeated calls add more conditions. */
    public fun withClass(vararg names: String) {
        for (name in names) {
            val token = name.trim(Char::isClassSeparator)
            require(token.isNotEmpty() && token.none(Char::isClassSeparator)) {
                "Pass each class separately to withClass"
            }
            classes.add(token)
        }
    }

    /** Require the attribute to exist, including when its value is empty. */
    public fun withAttribute(name: String) {
        attributeKeys.add(attributeName(name))
    }

    /** Require this exact, case-sensitive value as well as all previous conditions. */
    public fun withAttribute(name: String, value: String) {
        attributes.add(attributeName(name) to value)
    }

    /**
     * Readable CSS for diagnostics. Reapplying it as raw CSS can match additional values
     * because raw attribute equality ignores case. Use [withAttribute] for exact values.
     */
    override val toCssSelector: String get() = doc.toCssSelector.descendants(toString())

    override val searchRoot: DomTreeElement get() = doc.searchRoot
    // Keep the display selector readable. Raw CSS equality ignores case, so use literal patterns for lookups.
    override val query: String
        get() = doc.query.descendants(
            rawCssSelector.withCssFilters(withId, classes, attributeKeys, attributes, String::literalCondition),
        )

    /** Normalized text of the first match. Throws [ElementNotFoundException] on a miss. */
    public val text: String get() = findFirst().text

    /** Text of the first match, or null if absent. An empty element still returns "". */
    public val textOrNull: String? get() = findFirstOrNull()?.text

    /** One string per match, in document order. An empty selection gives an empty list. */
    public val eachText: List<String> get() = findAll().eachText

    /** Require the first element, preserving missing (null) and empty ("") attributes. */
    public fun attribute(attributeKey: String): String? = findFirst().attribute(attributeKey)

    /** Resolve an attribute on the first required match. See [DocElement.absoluteUrl]. */
    public fun absoluteUrl(attributeKey: String): String = findFirst().absoluteUrl(attributeKey)

    /** Run [read] once per element, scoped to that element. [findAll] still sees the whole list. */
    public fun <T> each(read: DocElement.() -> T): List<T> = findAll().map(read)

    // Let callers pass an extractor positionally inside a selector, e.g. ".lead" { findSingle(story) }.
    // The inherited overloads take an additional CSS string as their first argument.
    /** Read the first required match with [read]. */
    public fun <T> findFirst(read: DocElement.() -> T): T = findFirst(init = read)

    /** Skip [read] when no element matches. Errors in [read] propagate. */
    public fun <T> findFirstOrNull(read: DocElement.() -> T): T? = findFirstOrNull(init = read)

    /** Read the last required match with [read]. */
    public fun <T> findLast(read: DocElement.() -> T): T = findLast(init = read)

    /** Read the last match, or return null if the selection is empty. */
    public fun <T> findLastOrNull(read: DocElement.() -> T): T? = findLastOrNull(init = read)

    /** Require exactly one match before running [read]. */
    public fun <T> findSingle(read: DocElement.() -> T): T = findSingle(init = read)

    /** Read a single match. Zero or multiple matches return null. */
    public fun <T> findSingleOrNull(read: DocElement.() -> T): T? = findSingleOrNull(init = read)

    /** Read the match at the zero-based [index]. */
    public fun <T> findByIndex(index: Int, read: DocElement.() -> T): T = findByIndex(index, init = read)

    /** Skip [read] when [index] is outside the selection. */
    public fun <T> findByIndexOrNull(index: Int, read: DocElement.() -> T): T? =
        findByIndexOrNull(index, init = read)

    override fun toString(): String =
        rawCssSelector.withCssFilters(withId, classes, attributeKeys, attributes)

    private fun attributeName(name: String): String = name.trim().also { key ->
        require(key.isNotEmpty() && key.last() !in "!~$" && key.none { it.isWhitespace() || it in "[]='\"\\^*" }) {
            "Expected an attribute name, got '$name'"
        }
    }
}

// Describing existing markup must also work for names that are invalid as DSL filter inputs.
internal fun String.withCssFilters(
    id: String?,
    classes: Collection<String>,
    attributeKeys: Collection<String>,
    attributes: List<Pair<String, String>>,
    condition: String.() -> String = String::condition,
): String = buildString {
    id?.let { append("#").append(escapeCssIdentifier(it.filterNot(Char::isWhitespace))) }
    classes.forEach { append(".").append(escapeCssIdentifier(it)) }
    attributeKeys.forEach { append("[$it]") }
    attributes.forEach { [name, value] -> append("[$name").append(value.condition()).append("]") }
}.let { filters ->
    val raw = trim()
    if (filters.isEmpty()) raw else raw.mapSelectors { it + filters }
}

// The selector engine keeps backslashes in quoted values. Match the literal using its regex operator
// when neither kind of quote can delimit the value safely.
private fun String.condition(): String = when {
    '\\' !in this && '\'' !in this -> "='$this'"
    '\\' !in this && '"' !in this -> "=\"$this\""
    else -> literalCondition()
}

private fun String.literalCondition(): String = buildString {
    append("~=^")
    for (unit in this@literalCondition) {
        append("\\u").append(unit.code.toUShort().toHexString())
    }
    // A regex '$' can also match before a trailing newline on some targets.
    append("""(?![\s\S])""")
}
