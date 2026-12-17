package it.skrape.internal.parser.select

import it.skrape.internal.parser.util.StringUtil.normaliseWhitespace
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.ParseSettings

/** A predicate for one selector. Structural evaluators may cache matches during a traversal. */
internal sealed interface Evaluator {
    fun matches(root: Element, element: Element): Boolean

    fun matches(root: Element, node: Node): Boolean = when (node) {
        is Element -> matches(root, node)
        is LeafNode -> wantsNodes() && matches(root, node)
        else -> false
    }

    fun matches(root: Element, leafNode: LeafNode): Boolean = false
    fun wantsNodes(): Boolean = false

    /** Discard cached matches before evaluating a new subtree. */
    fun reset() = Unit

    /** Cheaper predicates run first. */
    fun cost(): Int = 5

    class Tag(private val tagName: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.nameIs(tagName)

        override fun cost(): Int = 1
    }

    class TagStartsWith(private val tagName: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.normalName().startsWith(tagName)
    }

    class TagEndsWith(private val tagName: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.normalName().endsWith(tagName)
    }

    class Id(private val id: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = id == element.id()

        override fun cost(): Int = 2
    }

    class Class(private val className: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.hasClass(className)

        override fun cost(): Int = 8
    }

    class Attribute(private val key: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.hasAttr(key)

        override fun cost(): Int = 2
    }

    class AttributeStarting(private val keyPrefix: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean =
            element.hasAttributes() && element.attributes().any { it.key.lowercase().startsWith(keyPrefix) }

        override fun cost(): Int = 6
    }

    class AttributeWithValue(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            element.hasAttr(key) && value.equals(element.attr(key), ignoreCase = true)

        override fun cost(): Int = 3
    }

    class AttributeWithValueNot(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            !value.equals(element.attr(key), ignoreCase = true)

        override fun cost(): Int = 3
    }

    class AttributeWithValueStarting(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            element.hasAttr(key) && element.attr(key).lowercase().startsWith(value)

        override fun cost(): Int = 4
    }

    class AttributeWithValueEnding(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            element.hasAttr(key) && element.attr(key).lowercase().endsWith(value)

        override fun cost(): Int = 4
    }

    class AttributeWithValueContaining(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            element.hasAttr(key) && element.attr(key).lowercase().contains(value)

        override fun cost(): Int = 6
    }

    class AttributeWithValueMatching(private val key: String, private val regex: Regex) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean =
            element.hasAttr(key) && regex.containsMatchIn(element.attr(key))

        override fun cost(): Int = 8
    }

    sealed class AttributeKeyPair(protected val key: String, value: String) : Evaluator {
        protected val value: String

        init {
            val quoted = value.startsWith("'") && value.endsWith("'") ||
                value.startsWith("\"") && value.endsWith("\"")
            val unquoted = if (quoted) {
                require(value.length > 1) { "Quoted value must have content" }
                value.substring(1, value.lastIndex)
            } else value
            this.value = unquoted.lowercase()
        }
    }

    object AllElements : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = true

        override fun cost(): Int = 10
    }

    class IndexLessThan(private val index: Int) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean =
            root != element && element.elementSiblingIndex() < index
    }

    class IndexGreaterThan(private val index: Int) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.elementSiblingIndex() > index
    }

    class IndexEquals(private val index: Int) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.elementSiblingIndex() == index
    }

    object IsLastChild : Evaluator {
        override fun matches(root: Element, element: Element): Boolean {
            val p = element.parent()
            return p != null && p !is Document && element === p.lastElementChild()
        }
    }

    /** An+B where n is non-negative. Avoid multiplying by the step, which can overflow. */
    sealed class CssNthEvaluator(private val step: Int, private val offset: Int) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean {
            val parent = element.parent() ?: return false
            if (parent is Document) return false
            val difference = position(parent, element).toLong() - offset
            return when {
                difference == 0L -> true
                step == 0 || (difference > 0) != (step > 0) -> false
                else -> difference % step == 0L
            }
        }

        protected abstract fun position(parent: Element, element: Element): Int
    }

    class IsNthChild(step: Int, offset: Int) : CssNthEvaluator(step, offset) {
        override fun position(parent: Element, element: Element): Int = element.elementSiblingIndex() + 1
    }

    class IsNthLastChild(step: Int, offset: Int) : CssNthEvaluator(step, offset) {
        override fun position(parent: Element, element: Element): Int =
            parent.childrenSize() - element.elementSiblingIndex()
    }

    class IsNthOfType(step: Int, offset: Int) : CssNthEvaluator(step, offset) {
        override fun position(parent: Element, element: Element): Int =
            (0..element.siblingIndex()).count { parent.childNode(it).nameIs(element.normalName()) }
    }

    class IsNthLastOfType(step: Int, offset: Int) : CssNthEvaluator(step, offset) {
        override fun position(parent: Element, element: Element): Int =
            (element.siblingIndex() until parent.childNodeSize()).count {
                parent.childNode(it).nameIs(element.normalName())
            }
    }

    object IsFirstChild : Evaluator {
        override fun matches(root: Element, element: Element): Boolean {
            val p = element.parent()
            return p != null && p !is Document && element === p.firstElementChild()
        }
    }

    object IsRoot : Evaluator {
        override fun matches(root: Element, element: Element): Boolean =
            element === (if (root is Document) root.firstElementChild() else root)

        override fun cost(): Int = 1
    }

    object IsOnlyChild : Evaluator {
        override fun matches(root: Element, element: Element): Boolean {
            val p = element.parent()
            return p != null && p !is Document && p.childrenSize() == 1
        }
    }

    object IsOnlyOfType : Evaluator {
        override fun matches(root: Element, element: Element): Boolean {
            val parent = element.parent()
            return parent != null && parent !is Document && (0 until parent.childNodeSize()).none { index ->
                val sibling = parent.childNode(index)
                sibling !== element && sibling is Element && sibling.nameIs(element.normalName())
            }
        }
    }

    object IsEmpty : Evaluator {
        override fun matches(root: Element, element: Element): Boolean =
            (0 until element.childNodeSize()).all { index ->
                when (val child = element.childNode(index)) {
                    is TextNode -> child.isBlank()
                    is Comment, is XmlDeclaration, is DocumentType -> true
                    else -> false
                }
            }
    }

    class ContainsText(searchText: String) : Evaluator {
        private val searchText: String = normaliseWhitespace(searchText).lowercase()

        override fun matches(root: Element, element: Element): Boolean =
            element.text().lowercase().contains(searchText)

        override fun cost(): Int = 10
    }

    class ContainsWholeText(private val searchText: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.wholeText().contains(searchText)

        override fun cost(): Int = 10
    }

    class ContainsWholeOwnText(private val searchText: String) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = element.wholeOwnText().contains(searchText)
    }

    class ContainsData(searchText: String) : Evaluator {
        private val searchText: String = searchText.lowercase()

        override fun matches(root: Element, element: Element): Boolean =
            element.data().lowercase().contains(searchText)
    }

    class ContainsOwnText(searchText: String) : Evaluator {
        private val searchText: String = normaliseWhitespace(searchText).lowercase()

        override fun matches(root: Element, element: Element): Boolean =
            element.ownText().lowercase().contains(searchText)
    }

    class Matches(private val pattern: Regex) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = pattern.containsMatchIn(element.text())

        override fun cost(): Int = 8
    }

    class MatchesOwn(private val pattern: Regex) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = pattern.containsMatchIn(element.ownText())

        override fun cost(): Int = 7
    }

    class MatchesWholeText(private val pattern: Regex) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean = pattern.containsMatchIn(element.wholeText())

        override fun cost(): Int = 8
    }

    class MatchesWholeOwnText(private val pattern: Regex) : Evaluator {
        override fun matches(root: Element, element: Element): Boolean =
            pattern.containsMatchIn(element.wholeOwnText())

        override fun cost(): Int = 7
    }

    /** Legacy selector retained for existing queries. Wraps text nodes in the selected tree. */
    object MatchText : Evaluator {
        override fun matches(root: Element, element: Element): Boolean {
            if (element is PseudoTextElement) return true
            val textNodes: List<TextNode> = element.textNodes()
            for (textNode in textNodes) {
                val pel =
                    PseudoTextElement(
                        it.skrape.internal.parser.Tag.valueOf(
                            element.tagName(),
                            element.tag.namespace,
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
