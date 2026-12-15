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
public class Json internal constructor() {
    private val elements = linkedMapOf<String, JsonElement>()

    @Suppress("MemberNameEqualsClassName")
    public fun json(init: Json.() -> Unit): Json = Json().also(init)

    public infix fun String.to(list: List<*>) {
        elements[this] = element(list)
    }

    public infix fun String.to(string: String?) {
        elements[this] = JsonPrimitive(string)
    }

    public infix fun String.to(number: Number?) {
        elements[this] = element(number)
    }

    public infix fun String.to(json: Json?) {
        elements[this] = element(json)
    }

    public infix fun String.to(boolean: Boolean?) {
        elements[this] = JsonPrimitive(boolean)
    }

    private fun element(value: Any?): JsonElement = when (value) {
        null -> JsonNull
        is Boolean -> JsonPrimitive(value)
        is Number -> {
            require(value !is Double || value.isFinite()) { "JSON requires finite numbers" }
            require(value !is Float || value.isFinite()) { "JSON requires finite numbers" }
            JsonPrimitive(value)
        }
        is Json -> JsonObject(value.elements.toMap())
        is List<*> -> JsonArray(value.map(::element))
        else -> JsonPrimitive(value.toString())
    }

    override fun toString(): String = JsonObject(elements).toString()
}

@SkrapeItDsl
public class Form internal constructor() {
    private val elements = mutableListOf<Pair<String, String>>()

    public infix fun String.to(string: String?) {
        elements += Pair(this, string.toString())
    }

    public infix fun String.to(number: Number?) {
        elements += Pair(this, number.toString())
    }

    public infix fun String.to(boolean: Boolean?) {
        elements += Pair(this, boolean.toString())
    }

    override fun toString(): String = elements.formUrlEncode()
}

private const val JSON = "application/json"
private const val XML = "text/xml"
private const val FORM = "application/x-www-form-urlencoded"
