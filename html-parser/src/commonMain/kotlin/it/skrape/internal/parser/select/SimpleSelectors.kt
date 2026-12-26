package it.skrape.internal.parser.select

import it.skrape.internal.dom.SelectorParseException
import it.skrape.internal.parser.*
import it.skrape.internal.parser.util.StringUtil

internal fun TokenQueue.byId(): Evaluator {
    val id: String = consumeCssIdentifier()
    require(id.isNotEmpty()) { "Expected a non-empty id" }
    return Evaluator.Id(id)
}

internal fun TokenQueue.byClass(): Evaluator {
    val className: String = consumeCssIdentifier()
    require(className.isNotEmpty()) { "Expected a class name" }
    return Evaluator.Class(className)
}

internal fun normalize(value: String): String = value.lowercase().trim { it <= ' ' }

internal fun TokenQueue.byTag(settings: ParseSettings): Evaluator {
    val name = settings.normalizeTag(consumeElementSelector())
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

internal fun TokenQueue.byAttribute(): Evaluator = TokenQueue(chompBalanced('[', ']')).use { attribute ->
    val key = attribute.consumeToAny(AttributeEvals).trim()
    require(key.isNotEmpty() && key != "abs:") { "Expected an attribute name" }
    when {
        attribute.isEmpty() -> attributePresence(key)
        attribute.matchChomp('=') -> Evaluator.AttributeWithValue(key, attribute.literalValue())
        attribute.matchChomp("!=") -> Evaluator.AttributeWithValueNot(key, attribute.literalValue())
        attribute.matchChomp("^=") -> Evaluator.AttributeWithValueStarting(key, attribute.literalValue())
        attribute.matchChomp("$=") -> Evaluator.AttributeWithValueEnding(key, attribute.literalValue())
        attribute.matchChomp("*=") -> Evaluator.AttributeWithValueContaining(key, attribute.literalValue())
        attribute.matchChomp("~=") ->
            Evaluator.AttributeWithValueMatching(key, selectorRegex(attribute.operand()))
        else -> throw SelectorParseException("Invalid attribute query")
    }
}

private fun TokenQueue.operand(): String = remainder().also {
    require(!StringUtil.isBlank(it)) { "Expected an attribute value" }
}

private fun TokenQueue.literalValue(): String = operand().trim { StringUtil.isWhitespace(it.code) }

private fun attributePresence(key: String): Evaluator = when {
    key.startsWith('^') -> Evaluator.AttributeStarting(key.drop(1))
    key == "*" -> Evaluator.AttributeStarting("")
    else -> Evaluator.Attribute(key)
}

internal fun TokenQueue.consumeParens(): String {
    require(matches('(')) { "Expected '('" }
    return chompBalanced('(', ')')
}

private val AttributeEvals = arrayOf("=", "!=", "^=", "$=", "*=", "~=")

// Some engines (notably JavaScript) only accept a separate case-insensitive flag.
private const val IGNORE_CASE = "(?i)"
private val supportsInlineFlags by lazy { runCatching { Regex(IGNORE_CASE) }.isSuccess }

internal fun selectorRegex(pattern: String): Regex =
    if (IGNORE_CASE in pattern && !supportsInlineFlags) {
        Regex(pattern.replace(IGNORE_CASE, ""), RegexOption.IGNORE_CASE)
    } else {
        Regex(pattern)
    }
