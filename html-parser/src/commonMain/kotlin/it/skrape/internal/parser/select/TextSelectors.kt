package it.skrape.internal.parser.select

import it.skrape.internal.parser.*
import it.skrape.internal.parser.select.NodeEvaluator.ContainsValue

internal class TextSelectors(private val tq: TokenQueue, private val inNodeContext: Boolean) {
    fun parse(name: String): Evaluator? = when (name) {
        "contains" -> contains(false)
        "containsOwn" -> contains(true)
        "containsWholeText" -> containsWholeText(false)
        "containsWholeOwnText" -> containsWholeText(true)
        "containsData" -> containsData()
        "matches" -> matches(false)
        "matchesOwn" -> matches(true)
        "matchesWholeText" -> matchesWholeText(false)
        "matchesWholeOwnText" -> matchesWholeText(true)
        else -> null
    }

    // pseudo selector :contains(text), containsOwn(text)
    private fun contains(own: Boolean): Evaluator {
        val query = if (own) ":containsOwn" else ":contains"
        val searchText: String = TokenQueue.unescape(tq.consumeParens())
        require(searchText.isNotEmpty()) { "$query(text) query must not be empty" }

        if (inNodeContext) return ContainsValue(searchText)

        return if (own) Evaluator.ContainsOwnText(searchText) else Evaluator.ContainsText(searchText)
    }

    private fun containsWholeText(own: Boolean): Evaluator {
        val query = if (own) ":containsWholeOwnText" else ":containsWholeText"
        val searchText: String = TokenQueue.unescape(tq.consumeParens())
        require(searchText.isNotEmpty()) { "$query(text) query must not be empty" }
        return if (own) Evaluator.ContainsWholeOwnText(searchText) else Evaluator.ContainsWholeText(searchText)
    }

    // pseudo selector :containsData(data)
    private fun containsData(): Evaluator {
        val searchText: String = TokenQueue.unescape(tq.consumeParens())
        require(searchText.isNotEmpty()) { ":containsData(text) query must not be empty" }
        return Evaluator.ContainsData(searchText)
    }

    // :matches(regex), matchesOwn(regex)
    private fun matches(own: Boolean): Evaluator {
        val query = if (own) ":matchesOwn" else ":matches"
        val regex = tq.consumeParens()           // don’t un-escape; any regex escapes are intentional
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
        val regex = tq.consumeParens() // don't unescape, as regex bits will be escaped
        require(regex.isNotEmpty()) { "$query(regex) query must not be empty" }
        val pattern = selectorRegex(regex)
        return if (own) {
            Evaluator.MatchesWholeOwnText(pattern)
        } else {
            Evaluator.MatchesWholeText(pattern)
        }
    }
}
