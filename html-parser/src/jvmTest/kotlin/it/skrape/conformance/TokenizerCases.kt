package it.skrape.conformance

import it.skrape.internal.parser.*
import it.skrape.internal.parser.nodes.XmlInfoset
import kotlinx.serialization.json.*

private val states = mapOf(
    "Data state" to TokeniserState.Data,
    "PLAINTEXT state" to TokeniserState.PLAINTEXT,
    "RCDATA state" to TokeniserState.Rcdata,
    "RAWTEXT state" to TokeniserState.Rawtext,
    "Script data state" to TokeniserState.ScriptData,
    "CDATA section state" to TokeniserState.CdataSection,
)
private val fields = setOf("description", "input", "output", "initialStates", "doubleEscaped", "lastStartTag", "errors")
private val escapedUnit = Regex("""\\u([A-Fa-f0-9]{4})""")
private const val HEX = 16
private const val TOKEN_LIMIT = 8192

internal fun tokenCases(name: String, data: String): List<TokenCase> {
    val xml = name == "xmlViolation.test"
    val key = if (xml) "xmlViolationTests" else "tests"
    val file = Json.parseToJsonElement(data).jsonObject
    check(file.keys.single() == key && file.getValue(key).jsonArray.isNotEmpty())
    return file.getValue(key).jsonArray.flatMapIndexed { index, element ->
        val case = element.jsonObject
        check(fields.containsAll(case.keys))
        val initial = case["initialStates"]?.jsonArray?.map { it.jsonPrimitive.content } ?: listOf("Data state")
        initial.map { state -> TokenCase("$name:${index + 1}", xml, states.getValue(state), case) }
    }
}

private fun JsonElement.expand(): JsonElement = when (this) {
    is JsonPrimitive -> if (isString) JsonPrimitive(content.expandUnits()) else this
    is JsonArray -> JsonArray(map { it.expand() })
    is JsonObject -> JsonObject(entries.associate { (key, value) -> key.expandUnits() to value.expand() })
}

private fun String.expandUnits() = escapedUnit.replace(this) { it.groupValues[1].toInt(HEX).toChar().toString() }

internal class TokenCase(
    val source: String,
    val xml: Boolean,
    private val initial: TokeniserState,
    private val case: JsonObject,
) {
    val id = "$source:$initial"
    private val escaped = case["doubleEscaped"]?.jsonPrimitive?.boolean == true
    private fun field(key: String) = case.getValue(key).let { if (escaped) it.expand() else it }

    fun verify() {
        val expected = field("output")
        val builder = HtmlTreeBuilder()
        val parser = Parser(builder)
        compare(id, expected, tokenize(builder, parser))
        if (xml) return
        parser.errorLimit = ERROR_LIMIT
        compare("$id with diagnostics", expected, tokenize(builder, parser))
        val errors = case["errors"]?.jsonArray.orEmpty().map { element ->
            val error = element.jsonObject
            HtmlParseError(
                error.getValue("code").jsonPrimitive.content,
                error.getValue("line").jsonPrimitive.int,
                error.getValue("col").jsonPrimitive.int,
            )
        }
        compare("$id errors", errors, parser.errors)
    }

    private fun tokenize(builder: HtmlTreeBuilder, parser: Parser): JsonArray {
        builder.initialiseParse(field("input").jsonPrimitive.content, "", parser)
        return try {
            val tokenizer = builder.tokeniser
            tokenizer.transition(initial)
            // Seed the last start tag without adding characters or shifting error positions.
            case["lastStartTag"]?.let {
                val prior = Token.StartTag(builder).rename(it.jsonPrimitive.content)
                tokenizer.emit(prior)
                check(tokenizer.read() === prior)
            }
            tokenizer.readTokens(xml)
        } finally {
            builder.completeParse()
        }
    }
}

private fun Tokeniser.readTokens(xml: Boolean): JsonArray = buildJsonArray {
    val text = StringBuilder()
    var count = 0
    do {
        check(++count <= TOKEN_LIMIT)
        val token = read()
        if (token is Token.Character) {
            text.append(if (xml) XmlInfoset.text(token.getData()) else token.getData())
        } else {
            if (text.isNotEmpty()) {
                add(buildJsonArray {
                    add("Character")
                    add(text.toString())
                })
                text.clear()
            }
            if (token !is Token.EOF) add(token.asJson(xml))
        }
        token.reset()
    } while (token !is Token.EOF)
}

private fun Token.asJson(xml: Boolean): JsonArray = buildJsonArray {
    when (val token = this@asJson) {
        is Token.StartTag -> {
            add("StartTag")
            add(token.name)
            val attributes = token.attributes?.toList().orEmpty()
            val values = attributes.associate {
                it.key to JsonPrimitive(if (xml) XmlInfoset.text(it.value) else it.value)
            }
            check(values.size == attributes.size) { "Duplicate attributes on ${token.name}" }
            add(JsonObject(values))
            if (token.selfClosing) add(true)
        }
        is Token.EndTag -> {
            add("EndTag")
            add(token.name)
        }
        is Token.ProcessingInstruction -> {
            add("ProcessingInstruction")
            add(token.target)
            add(token.data)
        }
        is Token.Comment -> {
            add("Comment")
            add(if (xml) XmlInfoset.comment(token.getData()) else token.getData())
        }
        is Token.Doctype -> {
            add("DOCTYPE")
            add(token.name.nullable())
            add(token.publicIdentifier.nullable())
            add(token.systemIdentifier.nullable())
            add(!token.forceQuirks)
        }
        else -> error("Unexpected token $token")
    }
}

private fun TokenData.nullable() = if (hasData()) JsonPrimitive(value()) else JsonNull
