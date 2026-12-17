package it.skrape.fetcher.request

import io.ktor.http.formUrlEncode
import it.skrape.SkrapeItDsl
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

@SkrapeItDsl
public class BodyBuilder internal constructor() {
    public var contentType: String = "text/plain"
    public var data: String = ""

    public fun json(json: String) {
        contentType = JSON
        data = json
    }

    public fun xml(xml: String) {
        contentType = XML
        data = xml
    }

    public fun form(form: String) {
        contentType = FORM
        data = form
    }

    public fun json(init: Json.() -> Unit) {
        Json().also(init).toBody()
    }

    public fun form(init: Form.() -> Unit) {
        Form().also(init).toBody()
    }

    private fun Json.toBody() {
        this@BodyBuilder.contentType = JSON
        this@BodyBuilder.data = toString()
    }

    private fun Form.toBody() {
        this@BodyBuilder.contentType = FORM
        this@BodyBuilder.data = toString()
    }
}

@SkrapeItDsl
@MustUseReturnValues
public class Json internal constructor() {
    private val elements = linkedMapOf<String, JsonElement>()

    /** Builds a nested object. Attach it to a field with `"child" to json { "id" to 7 }`. */
    @Suppress("MemberNameEqualsClassName")
    public fun json(init: Json.() -> Unit): Json = Json().also(init)

    /** Capture all types so an unsupported field cannot fall back to Kotlin's Pair builder. */
    public infix fun String.to(value: Any?) {
        elements[this] = element(this, value)
    }

    private fun element(field: String, value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is String -> JsonPrimitive(value)
        is Boolean -> JsonPrimitive(value)
        is Number -> {
            require(value !is Double || value.isFinite()) { "JSON field '$field' requires finite numbers" }
            require(value !is Float || value.isFinite()) { "JSON field '$field' requires finite numbers" }
            JsonPrimitive(value)
        }
        is Json -> JsonObject(value.elements.toMap())
        is List<*> -> JsonArray(value.map { element(field, it) })
        else -> throw IllegalArgumentException("Unsupported JSON value for field '$field'")
    }

    override fun toString(): String = JsonObject(elements).toString()
}

@SkrapeItDsl
public class Form internal constructor() {
    private val elements = mutableListOf<Pair<String, String>>()

    /** Append a scalar field. A null value is encoded as the literal text "null". */
    public infix fun String.to(value: Any?) {
        require(value == null || value is String || value is Number || value is Boolean) {
            "Unsupported form value for field '$this'"
        }
        elements += Pair(this, value.toString())
    }

    override fun toString(): String = elements.formUrlEncode()
}

private const val JSON = "application/json"
private const val XML = "text/xml"
private const val FORM = "application/x-www-form-urlencoded"
