package it.skrape.internal.parser.select

import it.skrape.internal.parser.helper.Validate
import it.skrape.internal.parser.util.Normalizer.lowerCase
import it.skrape.internal.parser.util.Normalizer.normalize
import it.skrape.internal.parser.util.StringUtil.normaliseWhitespace
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.ParseSettings

/**
 * An Evaluator tests if an element (or a node) meets the selector's requirements. Obtain an evaluator for a given CSS selector
 * with {@link Selector#evaluatorOf(String css)}. If you are executing the same selector on many elements (or documents), it
 * can be more efficient to compile and reuse an Evaluator than to reparse the selector on each invocation of select().
 * <p>Evaluators are thread-safe and may be used concurrently across multiple documents.</p>
 */
internal abstract class Evaluator protected constructor() {
    /**
     * Provides a Predicate for this Evaluator, matching the test Element.
     * @param root the root Element, for match evaluation
     * @return a predicate that accepts an Element to test for matches with this Evaluator
     */
    fun asPredicate(root: Element): (Element) -> Boolean = { element -> matches(root, element) }

    fun asNodePredicate(root: Element): (Node) -> Boolean {
        return { node: Node -> matches(root, node) }
    }

    /**
     * Test if the element meets the evaluator's requirements.
     *
     * @param root    Root of the matching subtree
     * @param element tested element
     * @return Returns <tt>true</tt> if the requirements are met or
     * <tt>false</tt> otherwise
     */
    abstract fun matches(root: Element, element: Element): Boolean

    open fun matches(root: Element, node: Node): Boolean {
        if (node is Element) {
            return matches(root, node)
        } else if (node is LeafNode && wantsNodes()) {
            return matches(root, node)
        }
        return false
    }

    open fun matches(root: Element, leafNode: LeafNode): Boolean {
        return false
    }

    open fun wantsNodes(): Boolean {
        return false
    }

    /**
     * Reset any internal state in this Evaluator before executing a new Collector evaluation.
     */
    open fun reset() {}

    /**
     * A relative evaluator cost function. During evaluation, Evaluators are sorted by ascending cost as an optimization.
     * @return the relative cost of this Evaluator
     */
    open fun cost(): Int {
        return 5 // a nominal default cost
    }

    /**
     * Evaluator for tag name
     */
    class Tag(private val tagName: String) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.nameIs(tagName)
        }

        override fun cost(): Int {
            return 1
        }
    }

    /**
     * Evaluator for tag name that starts with prefix; used for ns|*
     */
    class TagStartsWith(private val tagName: String) : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            return element.normalName().startsWith(tagName)
        }
    }

    /**
     * Evaluator for tag name that ends with suffix; used for *|el
     */
    class TagEndsWith(private val tagName: String) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.normalName().endsWith(tagName)
        }
    }

    /**
     * Evaluator for element id
     */
    class Id(private val id: String) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return id == element.id()
        }

        override fun cost(): Int {
            return 2
        }
    }

    /**
     * Evaluator for element class
     */
    class Class(private val className: String) : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            return element.hasClass(className)
        }

        override fun cost(): Int {
            return 8 // does whitespace scanning; more than .contains()
        }
    }

    /**
     * Evaluator for attribute name matching
     */
    class Attribute(private val key: String) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.hasAttr(key)
        }

        override fun cost(): Int {
            return 2
        }
    }

    /**
     * Evaluator for attribute name prefix matching
     */
    class AttributeStarting(keyPrefix: String) : Evaluator() {
        private val keyPrefix: String = lowerCase(keyPrefix)

        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            val values: List<it.skrape.internal.parser.nodes.Attribute> = element.attributes().toList()
            for (attribute in values) {
                if (lowerCase(attribute.key).startsWith(keyPrefix)) return true
            }
            return false
        }

        override fun cost(): Int {
            return 6
        }
    }

    /**
     * Evaluator for attribute name/value matching
     */
    class AttributeWithValue(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.hasAttr(key) && value.equals(element.attr(key), ignoreCase = true)
        }

        override fun cost(): Int {
            return 3
        }
    }

    /**
     * Evaluator for attribute name != value matching
     */
    class AttributeWithValueNot(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return !value.equals(element.attr(key), ignoreCase = true)
        }

        override fun cost(): Int {
            return 3
        }
    }

    /**
     * Evaluator for attribute name/value matching (value prefix)
     */
    class AttributeWithValueStarting(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean {
            return element.hasAttr(key) && lowerCase(element.attr(key)).startsWith(value) // value is lower case already
        }

        override fun cost(): Int {
            return 4
        }
    }

    /**
     * Evaluator for attribute name/value matching (value ending)
     */
    class AttributeWithValueEnding(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean {
            return element.hasAttr(key) && lowerCase(element.attr(key)).endsWith(value) // value is lower case
        }

        override fun cost(): Int {
            return 4
        }
    }

    /**
     * Evaluator for attribute name/value matching (value containing)
     */
    class AttributeWithValueContaining(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.hasAttr(key) && lowerCase(element.attr(key)).contains(value) // value is lower case
        }

        override fun cost(): Int {
            return 6
        }
    }

    /**
     * Evaluator for attribute name/value matching (value regex matching)
     */
    class AttributeWithValueMatching(key: String?, var regex: Regex) : Evaluator() {
        var key: String = normalize(key)

        override fun matches(root: Element, element: Element): Boolean {
            // TODO: test regex.find vs pattern.matcher
            return element.hasAttr(key) && regex.find(element.attr(key)) != null
        }

        override fun cost(): Int {
            return 8
        }
    }

    /**
     * Abstract evaluator for attribute name/value matching
     */
    abstract class AttributeKeyPair(key: String, value: String) : Evaluator() {
        var key: String
        var value: String

        init {
            var resultValue = value
            Validate.notEmpty(key)
            this.key = normalize(key)
            val quoted = resultValue.startsWith("'") && resultValue.endsWith("'")
                    || resultValue.startsWith("\"") && resultValue.endsWith("\"")
            if (quoted) {
                Validate.isTrue(value.length > 1, "Quoted value must have content");
                resultValue = value.substring(1, resultValue.length - 1)
            }

            this.value = lowerCase(resultValue) // only lowercase
        }
    }

    /**
     * Evaluator for any / all element matching
     */
    class AllElements : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            return true
        }

        override fun cost(): Int {
            return 10
        }
    }

    /**
     * Evaluator for matching by sibling index number (e &lt; idx)
     */
    class IndexLessThan(index: Int) : IndexEvaluator(index) {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return root != element && element.elementSiblingIndex() < index
        }
    }

    /**
     * Evaluator for matching by sibling index number (e &gt; idx)
     */
    class IndexGreaterThan(index: Int) : IndexEvaluator(index) {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.elementSiblingIndex() > index
        }
    }

    /**
     * Evaluator for matching by sibling index number (e = idx)
     */
    class IndexEquals(index: Int) : IndexEvaluator(index) {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.elementSiblingIndex() == index
        }
    }

    /**
     * Evaluator for matching the last sibling (css :last-child)
     */
    class IsLastChild : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            val p: Element? = element.parent()
            return p != null && p !is Document && element === p.lastElementChild()
        }
    }

    class IsFirstOfType : IsNthOfType(0, 1) {
    }

    class IsLastOfType : IsNthLastOfType(0, 1) {
    }

    /**
     * Base class for CSS :nth-* evaluators (e.g. :nth-child, :nth-of-type).
     */
    abstract class CssNthEvaluator(val a: Int, val b: Int) : Evaluator() {
        /** Convenience constructor for just an offset (a = 0). */
        constructor(offset: Int) : this(0, offset)

        override fun matches(root: Element, element: Element): Boolean {
            val parent = element.parent() ?: return false
            if (parent is Document) return false

            val pos = calculatePosition(root, element)
            return if (a == 0) {
                pos == b
            } else {
                (pos - b) * a >= 0 && (pos - b) % a == 0
            }
        }

        /** Returns the CSS pseudo-class (e.g. "nth-child"). */
        protected abstract fun getPseudoClass(): String

        /** Computes the position of [element] under [root]. */
        abstract fun calculatePosition(root: Element, element: Element): Int
    }

    /**
     * css-compatible Evaluator for :eq (css :nth-child)
     *
     * @see IndexEquals
     */
    class IsNthChild(a: Int, b: Int) : CssNthEvaluator(a, b) {
        override fun calculatePosition(root: Element, element: Element): Int =
            element.elementSiblingIndex() + 1

        override fun getPseudoClass(): String = "nth-child"
    }

    /**
     * css pseudo‑class :nth‑last‑child
     *
     * @see IndexEquals
     */
    class IsNthLastChild(a: Int, b: Int) : CssNthEvaluator(a, b) {
        override fun calculatePosition(root: Element, element: Element): Int {
            if (element.parent() == null) return 0
            return element.parent()!!.childrenSize() - element.elementSiblingIndex()
        }

        override fun getPseudoClass(): String = "nth-last-child"
    }

    /**
     * css pseudo‑class nth‑of‑type
     */
    open class IsNthOfType(a: Int, b: Int) : CssNthEvaluator(a, b) {
        override fun calculatePosition(root: Element, element: Element): Int {
            val parent = element.parent() ?: return 0

            var pos = 0
            val size = parent.childNodeSize()
            for (i in 0 until size) {
                val node = parent.childNode(i)
                if (node.normalName() == element.normalName()) pos++
                if (node == element) break
            }
            return pos
        }

        override fun getPseudoClass(): String = "nth-of-type"
    }

    /**
     * css pseudo‑class nth‑last‑of‑type
     */
    open class IsNthLastOfType(a: Int, b: Int) : CssNthEvaluator(a, b) {
        override fun calculatePosition(root: Element, element: Element): Int {
            if (element.parent() == null) return 0

            var pos = 0
            var next: Element? = element
            while (next != null) {
                if (next.normalName() == element.normalName()) pos++
                next = next.nextElementSibling()
            }
            return pos
        }

        override fun getPseudoClass(): String = "nth-last-of-type"
    }

    /**
     * Evaluator for matching the first sibling (css :first-child)
     */
    class IsFirstChild : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            val p: Element? = element.parent()
            return p != null && p !is Document && element === p.firstElementChild()
        }
    }

    /**
     * css3 pseudo-class :root
     * @see [:root selector](http://www.w3.org/TR/selectors/.root-pseudo)
     */
    class IsRoot : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            val r: Element? = if (root is Document) root.firstElementChild() else root
            return element === r
        }

        override fun cost(): Int {
            return 1
        }
    }

    class IsOnlyChild : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            val p: Element? = element.parent()
            return p != null && p !is Document && element.siblingElements().isEmpty()
        }
    }

    class IsOnlyOfType : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            val p: Element? = element.parent()
            if (p == null || p is Document) return false
            var pos = 0
            var next: Element? = p.firstElementChild()
            while (next != null) {
                if (next.normalName() == element.normalName()) pos++
                if (pos > 1) break
                next = next.nextElementSibling()
            }
            return pos == 1
        }
    }

    class IsEmpty : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            var n = element.firstChild()
            while (n != null) {
                if (n is TextNode) {
                    if (!n.isBlank()) return false // non-blank text: not empty
                } else if (!(n is Comment || n is XmlDeclaration || n is DocumentType)) {
                    return false; // non "blank" element: not empty
                }

                n = n.nextSibling()
            }

            return true
        }
    }

    /**
     * Abstract evaluator for sibling index matching
     *
     */
    abstract class IndexEvaluator(public var index: Int) : Evaluator()

    /**
     * Evaluator for matching Element (and its descendants) text
     */
    class ContainsText(searchText: String) : Evaluator() {
        private val searchText: String = lowerCase(normaliseWhitespace(searchText))

        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return lowerCase(element.text()).contains(searchText)
        }

        override fun cost(): Int {
            return 10
        }
    }

    /**
     * Evaluator for matching Element (and its descendants) wholeText. Neither the input nor the element text is
     * normalized. `:containsWholeText()`
     */
    class ContainsWholeText(private val searchText: String) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.wholeText().contains(searchText)
        }

        override fun cost(): Int {
            return 10
        }
    }

    /**
     * Evaluator for matching Element (but **not** its descendants) wholeText. Neither the input nor the element text is
     * normalized. `:containsWholeOwnText()`
     */
    class ContainsWholeOwnText(private val searchText: String) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return element.wholeOwnText().contains(searchText)
        }
    }

    /**
     * Evaluator for matching Element (and its descendants) data
     */
    class ContainsData(searchText: String?) : Evaluator() {
        private val searchText: String = lowerCase(searchText)

        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return lowerCase(element.data()).contains(searchText) // not whitespace normalized
        }
    }

    /**
     * Evaluator for matching Element's own text
     */
    class ContainsOwnText(searchText: String) : Evaluator() {
        private val searchText: String = lowerCase(normaliseWhitespace(searchText))

        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return lowerCase(element.ownText()).contains(searchText)
        }
    }

    /**
     * Evaluator for matching Element (and its descendants) text with regex
     */
    class Matches(private val pattern: Regex) : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            return pattern.containsMatchIn(element.text())
        }

        override fun cost(): Int = 8
    }

    /**
     * Evaluator for matching Element's own text with regex
     */
    class MatchesOwn(private val pattern: Regex) : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            return pattern.containsMatchIn(element.ownText())
        }

        override fun cost(): Int = 7
    }

    /**
     * Evaluator for matching Element (and its descendants) whole text with regex.
     */
    class MatchesWholeText(private val pattern: Regex) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return pattern.containsMatchIn(element.wholeText())
        }

        override fun cost(): Int = 8
    }

    /**
     * Evaluator for matching Element's own whole text with regex.
     */
    class MatchesWholeOwnText(private val pattern: Regex) : Evaluator() {
        override fun matches(
            root: Element,
            element: Element,
        ): Boolean {
            return pattern.containsMatchIn(element.wholeOwnText())
        }

        override fun cost(): Int = 7
    }

    /** Legacy selector retained for existing queries. Wraps text nodes in the selected tree. */
    class MatchText : Evaluator() {
        override fun matches(root: Element, element: Element): Boolean {
            if (element is PseudoTextElement) return true
            val textNodes: List<TextNode> = element.textNodes()
            for (textNode in textNodes) {
                val pel =
                    PseudoTextElement(
                        it.skrape.internal.parser.Tag.valueOf(
                            element.tagName(),
                            element.tag().namespace(),
                            ParseSettings.preserveCase,
                        ),
                        element.baseUri(),
                        element.attributes(),
                    )
                textNode.replaceWith(pel)
                pel.appendChild(textNode)
            }
            return false
        }

        override fun cost(): Int {
            return -1 // forces first evaluation, which prepares the DOM for later evaluator matches
        }
    }
}
