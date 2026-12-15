package it.skrape.selects

import it.skrape.SkrapeItDsl

/** Select elements with raw CSS or with the tag DSL. Only required lookups throw on a miss. */
@Suppress("TooManyFunctions")
@SkrapeItDsl
public abstract class CssSelectable internal constructor() {
    public abstract val toCssSelector: String

    internal abstract fun applySelector(rawCssSelector: String): List<DocElement>

    public fun <T> selection(cssSelector: String, init: CssSelector.() -> T): T =
        CssSelector(rawCssSelector = cssSelector, doc = this).init()

    public operator fun <T> String.invoke(init: CssSelector.() -> T): T =
        this@CssSelectable.selection(this, init)

    /** Returns all matches in document order, or an empty list. */
    public infix fun findAll(cssSelector: String): List<DocElement> = applySelector(cssSelector)

    /** Returns the current selection, or all elements when called on a document. */
    public fun findAll(): List<DocElement> = findAll("")

    public fun findByIndex(index: Int, cssSelector: String = ""): DocElement {
        val matches = findAll(cssSelector)
        return matches.getOrNull(index)
            ?: throw ElementNotFoundException(selectorPath(cssSelector), index, matches.size)
    }

    public fun findByIndexOrNull(index: Int, cssSelector: String = ""): DocElement? =
        findAll(cssSelector).getOrNull(index)

    public operator fun Int.invoke(cssSelector: String = ""): DocElement =
        findByIndex(this, cssSelector)

    public fun findBySelectorMatching(regex: Regex): List<DocElement> =
        findAll("*").filter { it.ownCssSelector.matches(regex) }

    public operator fun Regex.invoke(): List<DocElement> = findBySelectorMatching(this)

    /** Returns the first match or throws [ElementNotFoundException]. */
    public infix fun findFirst(cssSelector: String): DocElement =
        findFirstOrNull(cssSelector) ?: missing(cssSelector)

    public fun findFirst(): DocElement = findFirst("")

    public fun findFirstOrNull(cssSelector: String = ""): DocElement? =
        findAll(cssSelector).firstOrNull()

    public fun findLast(cssSelector: String = ""): DocElement =
        findLastOrNull(cssSelector) ?: missing(cssSelector)

    public fun findLastOrNull(cssSelector: String = ""): DocElement? =
        findAll(cssSelector).lastOrNull()

    /** Throws [ElementNotFoundException] for no matches and `IllegalArgumentException` for several. */
    public fun findSingle(cssSelector: String = ""): DocElement {
        val matches = findAll(cssSelector)
        if (matches.isEmpty()) missing(cssSelector)
        require(matches.size == 1) {
            "Expected one element for \"${selectorPath(cssSelector)}\", found ${matches.size}"
        }
        return matches.single()
    }

    /** Returns null for both zero matches and multiple matches, like `List.singleOrNull()`. */
    public fun findSingleOrNull(cssSelector: String = ""): DocElement? =
        findAll(cssSelector).singleOrNull()

    /** Runs [init] even when the selection is empty. */
    public fun <T> findAll(cssSelector: String = "", init: List<DocElement>.() -> T): T =
        findAll(cssSelector).init()

    public fun <T> findByIndex(index: Int, cssSelector: String = "", init: DocElement.() -> T): T =
        findByIndex(index, cssSelector).init()

    public fun <T> findByIndexOrNull(index: Int, cssSelector: String = "", init: DocElement.() -> T): T? =
        findByIndexOrNull(index, cssSelector)?.init()

    public operator fun <T> Int.invoke(cssSelector: String = "", init: DocElement.() -> T): T =
        this(cssSelector).init()

    public fun <T> findBySelectorMatching(regex: Regex, init: List<DocElement>.() -> T): T =
        findBySelectorMatching(regex).init()

    public operator fun <T> Regex.invoke(init: List<DocElement>.() -> T): T = this().init()

    public fun <T> findFirst(cssSelector: String = "", init: DocElement.() -> T): T =
        findFirst(cssSelector).init()

    /** Skips [init] on a miss. Exceptions from the selector or [init] still propagate. */
    public fun <T> findFirstOrNull(cssSelector: String = "", init: DocElement.() -> T): T? =
        findFirstOrNull(cssSelector)?.init()

    public fun <T> findLast(cssSelector: String = "", init: DocElement.() -> T): T =
        findLast(cssSelector).init()

    public fun <T> findLastOrNull(cssSelector: String = "", init: DocElement.() -> T): T? =
        findLastOrNull(cssSelector)?.init()

    public fun <T> findSingle(cssSelector: String = "", init: DocElement.() -> T): T =
        findSingle(cssSelector).init()

    public fun <T> findSingleOrNull(cssSelector: String = "", init: DocElement.() -> T): T? =
        findSingleOrNull(cssSelector)?.init()

    private fun selectorPath(cssSelector: String): String = "$toCssSelector $cssSelector".trim()

    private fun missing(cssSelector: String): Nothing =
        throw ElementNotFoundException(selectorPath(cssSelector))
}
