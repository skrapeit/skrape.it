package it.skrape.internal.parser.select

import it.skrape.internal.dom.SelectorParseException
import it.skrape.internal.parser.*
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.select.NodeEvaluator.InstanceType
import it.skrape.internal.parser.select.StructuralEvaluator.ImmediateParentRun

/**
 * Parses a CSS selector into an Evaluator tree.
 */
internal class QueryParser private constructor(query: String, private val settings: ParseSettings) : AutoCloseable {
    private val query = query.trim { it <= ' ' }
    private val tq = TokenQueue(this.query)
    private var inNodeContext = false // ::comment:contains should act on node value, vs element text

    /**
     * Parse the query. We use this simplified expression of the grammar:
     * <pre>
     * SelectorGroup   ::= Selector (',' Selector)*
     * Selector        ::= [ Combinator ] SimpleSequence ( Combinator SimpleSequence )*
     * SimpleSequence  ::= [ TypeSelector ] ( ID | Class | Attribute | Pseudo )*
     * Pseudo           ::= ':' Name [ '(' SelectorGroup ')' ]
     * Combinator      ::= S+         // descendant (whitespace)
     * | '>'       // child
     * | '+'       // adjacent sibling
     * | '~'       // general sibling
     * </pre>
     *
     * See <a href="https://www.w3.org/TR/selectors-4/#grammar">selectors-4</a> for the real thing
     */
    fun parse(): Evaluator {
        val eval = parseSelectorGroup()
        tq.consumeWhitespace()
        if (!tq.isEmpty()) unexpectedToken()
        return eval
    }

    private fun parseSelectorGroup(relative: Boolean = false): Evaluator {
        var left = parseSelector(relative)
        while (tq.matchChomp(',')) left = or(left, parseSelector(relative))
        return left
    }

    private fun parseSelector(relative: Boolean): Evaluator {
        tq.consumeWhitespace()
        val following = tq.matches('+') || tq.matches('~')
        var left = if (tq.current() in Combinators) StructuralEvaluator.Root else parseSimpleSequence()
        while (true) {
            val operator = nextCombinator() ?: break
            left = combinator(left, operator, parseSimpleSequence())
        }
        return if (relative) StructuralEvaluator.Has(left, following) else left
    }

    private fun nextCombinator(): Char? {
        val space = tq.consumeWhitespace()
        return when {
            tq.isEmpty() || tq.current() in SequenceEnders -> null
            tq.current() in Combinators -> tq.consume()
            space -> ' '
            else -> null
        }
    }

    private fun parseSimpleSequence(): Evaluator {
        tq.consumeWhitespace()
        var left = when {
            tq.current().isLetterOrDigit() || tq.matches('_') || tq.matches("*|") -> tq.byTag(settings)
            tq.matchChomp('*') -> Evaluator.AllElements
            else -> null
        }
        while (true) left = and(left, parseSubclass() ?: break)
        return left ?: unexpectedToken()
    }

    private fun unexpectedToken(): Nothing =
        throw SelectorParseException(
            "Could not parse query '$query': unexpected token at '${tq.remainder()}'",
        )

    private fun parseSubclass(): Evaluator? = when {
        tq.matchChomp('#') -> tq.byId()
        tq.matchChomp('.') -> tq.byClass()
        tq.matches('[') -> tq.byAttribute()
        tq.matchChomp("::") -> parseNodeSelector()
        tq.matchChomp(':') -> parsePseudoSelector()
        else -> null
    }

    private fun parsePseudoSelector(): Evaluator = when (val pseudo = tq.consumeCssIdentifier()) {
        "has" -> parseNested(pseudo)
        "is" -> StructuralEvaluator.Is(parseNested(pseudo))
        "not" -> StructuralEvaluator.Not(parseNested(pseudo))
        "empty" -> Evaluator.IsEmpty
        "blank" -> NodeEvaluator.BlankValue
        "root" -> Evaluator.IsRoot
        "matchText" -> Evaluator.MatchText
        else -> PositionSelectors(tq).parse(pseudo)
            ?: TextSelectors(tq, inNodeContext).parse(pseudo)
            ?: unexpectedToken()
    }

    // ::comment etc
    private fun parseNodeSelector(): Evaluator {
        val pseudo = tq.consumeCssIdentifier()
        val previousContext = inNodeContext
        inNodeContext = true

        var left: Evaluator = when (pseudo) {
            "node" -> InstanceType(Node::class)
            "leafnode" -> InstanceType(LeafNode::class)
            "text" -> InstanceType(TextNode::class)
            "comment" -> InstanceType(Comment::class)
            "data" -> InstanceType(DataNode::class)
            "cdata" -> InstanceType(CDataNode::class)
            else -> throw SelectorParseException(
                "Could not parse query '$query': unknown node type '::${pseudo}'",
            )
        }

        // Handle following subclasses in node context (like ::comment:contains())
        while (true) left = and(left, parseSubclass() ?: break)
        inNodeContext = previousContext
        return left
    }

    private fun parseNested(pseudo: String): Evaluator {
        require(tq.matchChomp('(')) { "Expected '(' after ':$pseudo'" }
        val nested = parseSelectorGroup(relative = pseudo == "has")
        require(tq.matchChomp(')')) { "Expected ')' after ':$pseudo' selector" }
        return nested
    }

    override fun close() {
        tq.close()
    }

    companion object {
        private val Combinators: CharArray = charArrayOf('>', '+', '~')
        private val SequenceEnders: CharArray = charArrayOf(',', ')')
        fun parse(query: String, settings: ParseSettings): Evaluator =
            try {
                QueryParser(query, settings).use { it.parse() }
            } catch (e: IllegalArgumentException) {
                throw SelectorParseException(e.message, e)
            }

        private fun combinator(left: Evaluator, combinator: Char, right: Evaluator): Evaluator =
            when (combinator) {
                '>' -> (left as? ImmediateParentRun ?: ImmediateParentRun(left)).apply { add(right) }
                ' ' -> and(StructuralEvaluator.Ancestor(left), right)
                '+' -> and(StructuralEvaluator.ImmediatePreviousSibling(left), right)
                '~' -> and(StructuralEvaluator.PreviousSibling(left), right)
                else -> throw SelectorParseException("Unknown combinator '$combinator'")
            }

        private fun or(left: Evaluator, right: Evaluator): Evaluator =
            if (left is CombiningEvaluator.Or) left.apply { add(right) } else CombiningEvaluator.Or(left, right)

        private fun and(left: Evaluator?, right: Evaluator): Evaluator = when (left) {
            null -> right
            is CombiningEvaluator.And -> left.apply { add(right) }
            else -> CombiningEvaluator.And(left, right)
        }

    }
}
