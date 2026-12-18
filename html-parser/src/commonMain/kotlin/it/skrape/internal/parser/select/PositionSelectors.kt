package it.skrape.internal.parser.select

import it.skrape.internal.parser.*
import it.skrape.internal.parser.util.StringUtil

internal class PositionSelectors(private val tq: TokenQueue) {
    fun parse(name: String): Evaluator? = when (name) {
        "lt" -> Evaluator.IndexLessThan(consumeIndex())
        "gt" -> Evaluator.IndexGreaterThan(consumeIndex())
        "eq" -> Evaluator.IndexEquals(consumeIndex())
        "nth-child" -> cssNthChild(last = false, ofType = false)
        "nth-last-child" -> cssNthChild(last = true, ofType = false)
        "nth-of-type" -> cssNthChild(last = false, ofType = true)
        "nth-last-of-type" -> cssNthChild(last = true, ofType = true)
        else -> fixedPosition(name)
    }

    private fun fixedPosition(name: String): Evaluator? = when (name) {
        "first-child" -> Evaluator.IsFirstChild
        "last-child" -> Evaluator.IsLastChild
        "first-of-type" -> Evaluator.IsNthOfType(0, 1)
        "last-of-type" -> Evaluator.IsNthLastOfType(0, 1)
        "only-child" -> Evaluator.IsOnlyChild
        "only-of-type" -> Evaluator.IsOnlyOfType
        else -> null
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
                val [coefficient, sign, digits] = match.destructured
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
        val (step, offset) = nthExpression(normalize(tq.consumeParens()))
        return when {
            ofType && last -> Evaluator.IsNthLastOfType(step, offset)
            ofType -> Evaluator.IsNthOfType(step, offset)
            last -> Evaluator.IsNthLastChild(step, offset)
            else -> Evaluator.IsNthChild(step, offset)
        }
    }

    private fun consumeIndex(): Int {
        val index = tq.consumeParens().trim { it <= ' ' }
        require(index.isNotEmpty() && index.all(StringUtil::isDigit)) { "Index must be numeric" }
        return index.toInt()
    }
}

private val NthStepOffset = Regex("""([+-]?[0-9]*)n(?:\s*([+-])\s*([0-9]+))?""")
private val NthOffset = Regex("""[+-]?[0-9]+""")
