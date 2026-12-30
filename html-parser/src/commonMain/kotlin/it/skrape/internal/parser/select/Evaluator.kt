package it.skrape.internal.parser.select

import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.util.StringUtil.normaliseWhitespace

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
    val selectsText: Boolean get() = false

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

    class Id(val id: String) : Evaluator {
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
        override fun matches(root: Element, element: Element): Boolean {
            val attributes = element.attributes ?: return false
            val ignoreCase = !element.preservesAttributeCase
            return attributes.any { it.key.startsWith(keyPrefix, ignoreCase) }
        }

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
            value.isNotEmpty() && element.hasAttr(key) && element.attr(key).lowercase().startsWith(value)

        override fun cost(): Int = 4
    }

    class AttributeWithValueEnding(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            value.isNotEmpty() && element.hasAttr(key) && element.attr(key).lowercase().endsWith(value)

        override fun cost(): Int = 4
    }

    class AttributeWithValueContaining(key: String, value: String) : AttributeKeyPair(key, value) {
        override fun matches(root: Element, element: Element): Boolean =
            value.isNotEmpty() && element.hasAttr(key) && element.attr(key).lowercase().contains(value)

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
    class CssNthEvaluator(
        private val step: Int,
        private val offset: Int,
        private val last: Boolean,
        private val ofType: Boolean,
    ) : Evaluator {
        private class Positions(val children: ChildList, val ranks: IntArray) {
            val revision = children.revision
        }

        private val positions = mutableMapOf<Element, Positions>()

        override fun reset() = positions.clear()

        override fun matches(root: Element, element: Element): Boolean {
            val parent = element.parent()
            if (parent == null || parent is Document) return false
            val difference = position(parent, element).toLong() - offset
            return when {
                difference == 0L -> true
                step == 0 || (difference > 0) != (step > 0) -> false
                else -> difference % step == 0L
            }
        }

        // A lazy traversal can resume after the caller has moved or replaced children.
        private fun position(parent: Element, element: Element): Int {
            val children = parent.childList ?: return 1
            val cached = positions[parent]
            val current = if (cached != null && cached.children === children && cached.revision == children.revision) {
                cached
            } else {
                Positions(children, indexSiblings(parent)).also { positions[parent] = it }
            }
            return current.ranks[element.siblingIndex()]
        }

        // Use the physical node index so text, comments and :matchText views need no separate lookup.
        private fun indexSiblings(parent: Element): IntArray {
            val result = IntArray(parent.childNodeSize())
            val counts = if (ofType) mutableMapOf<String, Int>() else null
            var position = 0
            for (index in if (last) result.indices.reversed() else result.indices) {
                val child = parent.childNode(index) as? Element ?: continue
                if (counts == null) {
                    result[index] = ++position
                } else {
                    val type = child.normalName()
                    val rank = (counts[type] ?: 0) + 1
                    counts[type] = rank
                    result[index] = rank
                }
            }
            return result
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

    object MatchText : Evaluator {
        override val selectsText: Boolean = true
        override fun matches(root: Element, element: Element): Boolean = element is PseudoTextElement
    }
}
