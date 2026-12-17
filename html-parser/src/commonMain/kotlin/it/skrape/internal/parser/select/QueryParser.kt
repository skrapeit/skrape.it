package it.skrape.internal.parser.select

import it.skrape.internal.parser.util.StringUtil
import it.skrape.internal.parser.nodes.*
import it.skrape.internal.parser.TokenQueue
import it.skrape.internal.parser.select.NodeEvaluator.ContainsValue
import it.skrape.internal.parser.select.NodeEvaluator.InstanceType
import it.skrape.internal.parser.select.StructuralEvaluator.ImmediateParentRun

/**
 * Parses a CSS selector into an Evaluator tree.
 */
internal class QueryParser private constructor(query: String) : AutoCloseable {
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

    private fun parseSelectorGroup(): Evaluator {
        var left = parseSelector()
        while (tq.matchChomp(',')) left = or(left, parseSelector())
        return left
    }

    private fun parseSelector(): Evaluator {
        tq.consumeWhitespace()
        var left = if (tq.current() in Combinators) StructuralEvaluator.Root else parseSimpleSequence()
        while (true) {
            val space = tq.consumeWhitespace()
            val operator = when {
                tq.isEmpty() || tq.current() in SequenceEnders -> break
                tq.current() in Combinators -> tq.consume()
                space -> ' '
                else -> break
            }
            left = combinator(left, operator, parseSimpleSequence())
        }
        return left
    }

    private fun parseSimpleSequence(): Evaluator {
        tq.consumeWhitespace()
        var left = when {
            tq.matchesWord() || tq.matches('_') || tq.matches("*|") -> byTag()
            tq.matchChomp('*') -> Evaluator.AllElements
            else -> null
        }
        while (true) left = and(left, parseSubclass() ?: break)
        return left ?: unexpectedToken()
    }

    private fun unexpectedToken(): Nothing =
        throw Selector.SelectorParseException(
            "Could not parse query '$query': unexpected token at '${tq.remainder()}'",
        )

    private fun parseSubclass(): Evaluator? = when {
        tq.matchChomp('#') -> byId()
        tq.matchChomp('.') -> byClass()
        tq.matches('[') -> byAttribute()
        tq.matchChomp("::") -> parseNodeSelector()
        tq.matchChomp(':') -> parsePseudoSelector()
        else -> null
    }

    private fun parsePseudoSelector(): Evaluator {
        val pseudo: String = tq.consumeCssIdentifier()
        return when (pseudo) {
            "lt" -> Evaluator.IndexLessThan(consumeIndex())
            "gt" -> Evaluator.IndexGreaterThan(consumeIndex())
            "eq" -> Evaluator.IndexEquals(consumeIndex())
            "has" -> StructuralEvaluator.Has(parseNested(pseudo))
            "is" -> StructuralEvaluator.Is(parseNested(pseudo))
            "contains" -> contains(false)
            "containsOwn" -> contains(true)
            "containsWholeText" -> containsWholeText(false)
            "containsWholeOwnText" -> containsWholeText(true)
            "containsData" -> containsData()
            "matches" -> matches(false)
            "matchesOwn" -> matches(true)
            "matchesWholeText" -> matchesWholeText(false)
            "matchesWholeOwnText" -> matchesWholeText(true)
            "not" -> not()
            "nth-child" -> cssNthChild(last = false, ofType = false)
            "nth-last-child" -> cssNthChild(last = true, ofType = false)
            "nth-of-type" -> cssNthChild(last = false, ofType = true)
            "nth-last-of-type" -> cssNthChild(last = true, ofType = true)
            "first-child" -> Evaluator.IsFirstChild
            "last-child" -> Evaluator.IsLastChild
            "first-of-type" -> Evaluator.IsNthOfType(0, 1)
            "last-of-type" -> Evaluator.IsNthLastOfType(0, 1)
            "only-child" -> Evaluator.IsOnlyChild
            "only-of-type" -> Evaluator.IsOnlyOfType
            "empty" -> Evaluator.IsEmpty
            "blank" -> NodeEvaluator.BlankValue
            "root" -> Evaluator.IsRoot
            "matchText" -> Evaluator.MatchText
            else -> throw Selector.SelectorParseException(
                "Could not parse query '$query': unexpected token at '${tq.remainder()}'",
            )
        }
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
            else -> throw Selector.SelectorParseException(
                "Could not parse query '$query': unknown node type '::${pseudo}'",
            )
        }

        // Handle following subclasses in node context (like ::comment:contains())
        while (true) left = and(left, parseSubclass() ?: break)
        inNodeContext = previousContext
        return left
    }

    private fun byId(): Evaluator {
        val id: String = tq.consumeCssIdentifier()
        require(id.isNotEmpty()) { "Expected a non-empty id" }
        return Evaluator.Id(id)
    }

    private fun byClass(): Evaluator {
        val className: String = tq.consumeCssIdentifier()
        require(className.isNotEmpty()) { "Expected a class name" }
        return Evaluator.Class(className.trim { it <= ' ' })
    }

    private fun normalize(value: String): String = value.lowercase().trim { it <= ' ' }

    private fun byTag(): Evaluator {
        val name = normalize(tq.consumeElementSelector())
        require(name.isNotEmpty()) { "Expected a tag name" }
        return when {
            name.startsWith("*|") -> {
                val local = name.removePrefix("*|")
                CombiningEvaluator.Or(Evaluator.Tag(local), Evaluator.TagEndsWith(":$local"))
            }
            name.endsWith("|*") -> Evaluator.TagStartsWith(name.dropLast(2) + ":")
            else -> Evaluator.Tag(name.replace('|', ':'))
        }
    }

    private fun byAttribute(): Evaluator = TokenQueue(tq.chompBalanced('[', ']')).use { attribute ->
        val key = normalize(attribute.consumeToAny(AttributeEvals))
        require(key.isNotEmpty() && key != "abs:") { "Expected an attribute name" }
        when {
            attribute.isEmpty() -> attributePresence(key)
            attribute.matchChomp('=') -> Evaluator.AttributeWithValue(key, attribute.remainder())
            attribute.matchChomp("!=") -> Evaluator.AttributeWithValueNot(key, attribute.remainder())
            attribute.matchChomp("^=") -> Evaluator.AttributeWithValueStarting(key, attribute.remainder())
            attribute.matchChomp("$=") -> Evaluator.AttributeWithValueEnding(key, attribute.remainder())
            attribute.matchChomp("*=") -> Evaluator.AttributeWithValueContaining(key, attribute.remainder())
            attribute.matchChomp("~=") ->
                Evaluator.AttributeWithValueMatching(key, selectorRegex(attribute.remainder()))
            else -> throw Selector.SelectorParseException("Invalid attribute query '$query'")
        }
    }

    private fun attributePresence(key: String): Evaluator = when {
        key.startsWith('^') -> Evaluator.AttributeStarting(key.drop(1))
        key == "*" -> Evaluator.AttributeStarting("")
        else -> Evaluator.Attribute(key)
    }

    private data class NthExpression(val step: Int, val offset: Int)

    private fun nthExpression(arg: String): NthExpression = when (arg) {
        "odd" -> NthExpression(2, 1)
        "even" -> NthExpression(2, 0)
        else -> {
            val match = NthStepOffset.matchEntire(arg)
            if (match == null) {
                require(NthOffset.matches(arg)) { "Invalid nth-index '$arg'" }
                NthExpression(0, arg.toInt())
            } else {
                val (coefficient, sign, digits) = match.destructured
                val step = when (coefficient) {
                    "", "+" -> 1
                    "-" -> -1
                    else -> coefficient.toInt()
                }
                val offset = if (digits.isEmpty()) 0 else (sign + digits).toInt()
                NthExpression(step, offset)
            }
        }
    }

    private fun cssNthChild(last: Boolean, ofType: Boolean): Evaluator {
        val (step, offset) = nthExpression(normalize(consumeParens()))
        return when {
            ofType && last -> Evaluator.IsNthLastOfType(step, offset)
            ofType -> Evaluator.IsNthOfType(step, offset)
            last -> Evaluator.IsNthLastChild(step, offset)
            else -> Evaluator.IsNthChild(step, offset)
        }
    }

    private fun consumeParens(): String {
        require(tq.matches('(')) { "Expected '(' in '$query'" }
        return tq.chompBalanced('(', ')')
    }

    private fun consumeIndex(): Int {
        val index = consumeParens().trim { it <= ' ' }
        require(StringUtil.isNumeric(index)) { "Index must be numeric" }
        return index.toInt()
    }

    private fun parseNested(pseudo: String): Evaluator {
        require(tq.matchChomp('(')) { "Expected '(' after ':$pseudo'" }
        val nested = parseSelectorGroup()
        require(tq.matchChomp(')')) { "Expected ')' after ':$pseudo' selector" }
        return nested
    }

    // pseudo selector :contains(text), containsOwn(text)
    private fun contains(own: Boolean): Evaluator {
        val query = if (own) ":containsOwn" else ":contains"
        val searchText: String = TokenQueue.unescape(consumeParens())
        require(searchText.isNotEmpty()) { "$query(text) query must not be empty" }

        if (inNodeContext) return ContainsValue(searchText)

        return if (own) Evaluator.ContainsOwnText(searchText) else Evaluator.ContainsText(searchText)
    }

    private fun containsWholeText(own: Boolean): Evaluator {
        val query = if (own) ":containsWholeOwnText" else ":containsWholeText"
        val searchText: String = TokenQueue.unescape(consumeParens())
        require(searchText.isNotEmpty()) { "$query(text) query must not be empty" }
        return if (own) Evaluator.ContainsWholeOwnText(searchText) else Evaluator.ContainsWholeText(searchText)
    }

    // pseudo selector :containsData(data)
    private fun containsData(): Evaluator {
        val searchText: String = TokenQueue.unescape(consumeParens())
        require(searchText.isNotEmpty()) { ":containsData(text) query must not be empty" }
        return Evaluator.ContainsData(searchText)
    }

    // :matches(regex), matchesOwn(regex)
    private fun matches(own: Boolean): Evaluator {
        val query = if (own) ":matchesOwn" else ":matches"
        val regex = consumeParens()           // don’t un-escape; any regex escapes are intentional
        require(regex.isNotEmpty()) { "$query(regex) query must not be empty" }

        val compiled = selectorRegex(regex)

        return when {
            inNodeContext -> NodeEvaluator.MatchesValue(compiled)
            own -> Evaluator.MatchesOwn(compiled)
            else -> Evaluator.Matches(compiled)
        }
    }

    // :matches(regex), matchesOwn(regex)
    private fun matchesWholeText(own: Boolean): Evaluator {
        val query = if (own) ":matchesWholeOwnText" else ":matchesWholeText"
        val regex = consumeParens() // don't unescape, as regex bits will be escaped
        require(regex.isNotEmpty()) { "$query(regex) query must not be empty" }
        val pattern = selectorRegex(regex)
        return if (own) {
            Evaluator.MatchesWholeOwnText(pattern)
        } else {
            Evaluator.MatchesWholeText(pattern)
        }
    }

    // :not(selector)
    private operator fun not(): Evaluator {
        val subQuery = consumeParens()
        require(subQuery.isNotEmpty()) { ":not(selector) subselect must not be empty" }
        return StructuralEvaluator.Not(parse(subQuery))
    }

    override fun close() {
        tq.close()
    }

    companion object {
        private val Combinators: CharArray = charArrayOf('>', '+', '~')
        private val SequenceEnders: CharArray = charArrayOf(',', ')')
        private val AttributeEvals = arrayOf("=", "!=", "^=", "$=", "*=", "~=")

        fun parse(query: String): Evaluator =
            try {
                QueryParser(query).use { it.parse() }
            } catch (e: IllegalArgumentException) {
                throw Selector.SelectorParseException(e.message, e)
            }

        fun combinator(left: Evaluator, combinator: Char, right: Evaluator): Evaluator {
            when (combinator) {
                '>' -> {
                    val run = left as? ImmediateParentRun ?: ImmediateParentRun(left)
                    run.add(right)
                    return run
                }

                ' ' -> return and(StructuralEvaluator.Ancestor(left), right)
                '+' -> return and(StructuralEvaluator.ImmediatePreviousSibling(left), right)
                '~' -> return and(StructuralEvaluator.PreviousSibling(left), right)
                else -> throw Selector.SelectorParseException("Unknown combinator '$combinator'")
            }
        }

        /** Merge two evals into an Or.  */
        fun or(left: Evaluator, right: Evaluator): Evaluator {
            if (left is CombiningEvaluator.Or) {
                left.add(right)
                return left
            }
            return CombiningEvaluator.Or(left, right)
        }

        /** Merge two evals into an And.  */
        fun and(left: Evaluator?, right: Evaluator): Evaluator {
            if (left == null) return right
            if (left is CombiningEvaluator.And) {
                left.add(right)
                return left
            }
            return CombiningEvaluator.And(left, right)
        }

        // Some engines (notably JavaScript) only accept a separate case-insensitive flag.
        private const val IGNORE_CASE = "(?i)"
        private val supportsInlineFlags by lazy { runCatching { Regex(IGNORE_CASE) }.isSuccess }

        private fun selectorRegex(pattern: String): Regex =
            if (IGNORE_CASE in pattern && !supportsInlineFlags) {
                Regex(pattern.replace(IGNORE_CASE, ""), RegexOption.IGNORE_CASE)
            } else {
                Regex(pattern)
            }

        // pseudo selectors :first-child, :last-child, :nth-child, ...
        private val NthStepOffset = Regex("""([+-]?[0-9]*)n(?:\s*([+-])\s*([0-9]+))?""")
        private val NthOffset = Regex("""[+-]?[0-9]+""")
    }
}
