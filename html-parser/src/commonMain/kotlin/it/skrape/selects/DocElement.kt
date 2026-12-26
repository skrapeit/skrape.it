package it.skrape.selects

import it.skrape.SkrapeItDsl
import it.skrape.internal.dom.DomElement
import it.skrape.internal.dom.classTokens

@Suppress("TooManyFunctions")
@SkrapeItDsl
public class DocElement internal constructor(
    override val element: DomElement,
) : DomTreeElement() {
    /**
     * Get the name of the tag for this element. E.g. `div`.
     *
     * @return String of the tag's name
     */
    public val tagName: String get() = element.tagName

    /**
     * Gets the text owned by this element only; does not get the combined text of all children.
     * For example, given HTML `<p>Hello <b>there</b> now!</p>`, `p.ownText()` returns `"Hello now!"`,
     * whereas `text` returns `"Hello there now!"`.
     * Note that the text within the `b` element is not returned, as it is not a direct child of the `p` element.
     *
     * @return unencoded text, or empty string if none.
     * @see text
     */
    public val ownText: String get() = details.ownText

    /**
     * Get the (unencoded) text of all children of this element, including any newlines and spaces present in the
     * original.
     *
     * @return unencoded, un-normalized text
     * @see #text()
     */
    public val wholeText: String get() = details.wholeText

    /**
     * Concatenates descendant text in tree order, as in the DOM's `Element.textContent`.
     * Preserves whitespace and script and style data. Skips comments and the contents
     * of HTML `<template>` elements. Unlike [wholeText], inserts no line breaks for `<br>`.
     */
    public val textContent: String get() = element.textContent

    /**
     * Get all the element's attributes.
     * @return Map<String, String>> of attribute key value pairs
     */
    public val attributes: Map<String, String> get() = details.attributes

    /**
     * Get all attribute keys of the element.
     * @return List<String>
     */
    public val attributeKeys: List<String> get() = details.attributeKeys

    /**
     * Get all attribute values of the element.
     * @return List<String>
     */
    public val attributeValues: List<String> get() = details.attributeValues

    /** Returns null for a missing attribute and an empty string for a present, empty attribute. */
    public infix fun attribute(attributeKey: String): String? = element.attribute(attributeKey)

    /**
     * Resolves a URL-valued attribute against the document's base URI, ignoring surrounding ASCII spaces.
     * Returns an empty string if the attribute is absent or cannot be resolved.
     */
    public fun absoluteUrl(attributeKey: String): String = element.absoluteUrl(attributeKey)

    public fun hasAttribute(attributeKey: String): Boolean = attribute(attributeKey) != null

    /**
     * Get all data-attributes of the element.
     * @return Map<String, String>> of data-attributes as key value pairs
     */
    public val dataAttributes: Map<String, String> get() = details.dataAttributes

    /**
     * Gets the literal value of this element's "class" attribute,
     * which may include multiple class names, space separated.
     * (E.g. on <div class="header gray"> returns, "header gray")
     * @return String of the literal class attribute, or empty string if no class attribute set.
     */
    public val className: String get() = attribute("class").orEmpty().trim()

    /**
     * Get all the element's class names. E.g. on element <div class="header gray">,
     * returns a set of two elements "header", "gray".
     * @return Set<String> distinct classnames, empty if no class attribute
     */
    public val classNames: Set<String> get() = details.classNames

    /**
     * Case-insensitive check if this element has a class.
     * @return Boolean
     */
    public fun hasClass(className: String): Boolean =
        classNames.any { it.equals(className, ignoreCase = true) }

    /**
     * Gets the literal value of this element's "id" attribute.
     * (E.g. on <div id="main"> returns, "main")
     * @return String of the literal id attribute value, or empty string if no id attribute set.
     */
    public val id: String get() = attribute("id").orEmpty().trim()

    /**
     * Get this element's parent and ancestors, up to the document root.
     * @return List<DocElement> of parents, closest first.
     */
    public val parents: List<DocElement> get() = details.parents

    /**
     * Get this element's parent and ancestors, up to the document root as lambda.
     * @return T
     */
    public fun <T> parents(init: List<DocElement>.() -> T): T = parents.init()

    /**
     * Get this element's parent element.
     * @return DocElement
     */
    public val parent: DocElement get() = parentOrNull ?: throw ElementNotFoundException("parent")

    public val parentOrNull: DocElement? get() = parents.firstOrNull()

    /**
     * Get this element's parent element as lambda.
     * @return T
     */
    public fun <T> parent(init: DocElement.() -> T): T = parent.init()

    /**
     * Get all elements that are siblings of this element.
     * @return List<DocElement> of all siblings.
     */
    public val siblings: List<DocElement> get() = details.siblings

    /**
     * Get all elements that are siblings of this element as lambda.
     * @return T
     */
    public fun <T> siblings(init: List<DocElement>.() -> T): T = siblings.init()

    /**
     * Get a CSS selector that will uniquely select this element.
     * If the element has an ID, returns #id; otherwise returns the parent (if any) CSS selector, followed by '>',
     * followed by a unique selector for the element (tag.class.class:nth-child(n)).
     * @return String representing the CSS Path that can be used to retrieve the element in a selector.
     */
    override val toCssSelector: String
        get() = element.cssSelector

    public val parentsCssSelector: String get() = details.parentsCssSelector

    public val ownCssSelector: String get() = details.ownCssSelector

    // A broad selector can match hundreds of thousands of nodes. Allocate derived caches on first use.
    private val details by lazy { Details() }

    private inner class Details {
        val ownText: String by lazy { element.ownText }
        val wholeText: String by lazy { element.wholeText }
        val attributes: Map<String, String> by lazy { element.attributeMap }
        val attributeKeys: List<String> by lazy { attributes.map { it.key } }
        val attributeValues: List<String> by lazy { attributes.map { it.value } }
        val dataAttributes: Map<String, String> by lazy { attributes.filter { it.key.startsWith("data-") } }
        val classNames: Set<String> by lazy { classTokens(attribute("class").orEmpty()) }
        val parents: List<DocElement> by lazy { element.parents.map(::DocElement) }
        val siblings: List<DocElement> by lazy { element.siblings.map(::DocElement) }
        val parentsCssSelector: String by lazy {
            parents.asReversed().joinToString(" > ") { it.tagName }
        }
        val ownCssSelector: String by lazy {
            formatCssSelector(
                selector = tagName,
                id = id.ifBlank { null },
                classes = classNames,
                attributeKeys = attributes.filterValues { it.isBlank() }.keys,
                attributes = attributes.filter { [key, value] ->
                    key != "id" && key != "class" && value.isNotBlank()
                }.toList(),
            )
        }
    }
}

public val List<DocElement>.text: String
    get(): String = joinToString(separator = " ") { it.text }

public val List<DocElement>.html: String
    get(): String = joinToString(separator = "\n") { it.outerHtml }

public val List<DocElement>.eachText: List<String>
    get(): List<String> = map { it.text }

public val List<DocElement>.eachTagName: List<String>
    get(): List<String> = map { it.tagName }

/** Keeps each element's attributes together, including empty maps. */
public val List<DocElement>.eachAttribute: List<Map<String, String>>
    get() = map { it.attributes }

public val List<DocElement>.eachDataAttribute: List<Map<String, String>>
    get() = map { it.dataAttributes }

public infix fun List<DocElement>.attribute(attributeKey: String): String =
    eachAttribute(attributeKey).joinToString()

/** Returns the values on the selected elements, skipping only missing attributes. */
public infix fun List<DocElement>.eachAttribute(attributeKey: String): List<String> =
    mapNotNull { it.attribute(attributeKey) }

public val List<DocElement>.eachClassName: List<String>
    get(): List<String> = flatMap { it.classNames }.distinct()

public val List<DocElement>.eachHref: List<String>
    get(): List<String> = eachAttribute("href")

public val List<DocElement>.eachSrc: List<String>
    get(): List<String> = eachAttribute("src")
