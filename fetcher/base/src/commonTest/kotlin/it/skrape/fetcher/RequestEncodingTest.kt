package it.skrape.fetcher

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class RequestEncodingTest {
    @Test
    fun acceptsLiteralNullsAndChecksTheRuntimeTypeOfFields() {
        val request = Request()
        val value: Any = "hello"
        request.headers { "Message" to value }
        assertEquals("hello", request.headers["Message"])
        request.body { json { "message" to value; "discount" to null } }
        assertEquals("""{"message":"hello","discount":null}""", request.body)
        request.body { form { "message" to value; "discount" to null } }
        assertEquals("message=hello&discount=null", request.body)
    }

    @Test
    fun unsupportedFieldsCannotSilentlyBecomePairs() {
        val request = Request()
        val headerError = assertFailsWith<IllegalArgumentException> { request.headers { "X-Retries" to 3 } }
        assertContains(headerError.message.orEmpty(), "X-Retries")
        val jsonError = assertFailsWith<IllegalArgumentException> {
            request.body { json { "items" to listOf("ok", Any()) } }
        }
        assertContains(jsonError.message.orEmpty(), "items")
        val formError = assertFailsWith<IllegalArgumentException> { request.body { form { "names" to listOf("a") } } }
        assertContains(formError.message.orEmpty(), "names")
        assertEquals(emptyMap(), request.headers)
        assertEquals(null, request.body)
    }

    @Test
    fun escapesKeysStringsAndArrayElements() {
        val key = "a\"key" + '\\' + '\n'
        val text = """Lena "L" Müller""" + '\n' + '\t' + '\\' + '\u0001' + "☃"
        val request = Request()
        request.body {
            json {
                key to text
                "items" to listOf(text, true, 23, null, json { key to text }, listOf(text))
            }
        }
        val value = Json.parseToJsonElement(requireNotNull(request.body)).jsonObject
        assertEquals(JsonPrimitive(text), value[key])
        val items = value["items"] as JsonArray
        assertEquals(JsonPrimitive(text), items[0])
        assertEquals(JsonPrimitive(true), items[1])
        assertEquals(JsonPrimitive(23), items[2])
        assertEquals(JsonNull, items[3])
        assertEquals(JsonPrimitive(text), items[4].jsonObject[key])
        assertEquals(JsonArray(listOf(JsonPrimitive(text))), items[5])
    }

    @Test
    fun appendsEncodedParametersInOrderWithoutRewritingTheExistingUrl() {
        val request = Request(url = "https://example.test/a%2Fb?old=a%2Bb&flag#p%20q")
        request.url {
            queryParam {
                "a&b" to "Müller + 100%="
                "tag" to "one"
                +"a=b"
                "tag" to "two"
            }
            queryParam { "raw" to "%20" }
        }
        assertEquals(
            "https://example.test/a%2Fb?old=a%2Bb&flag&a%26b=M%C3%BCller%20%2B%20100%25%3D" +
                "&tag=one&a%3Db&tag=two&raw=%2520#p%20q",
            request.url,
        )
    }

    @Test
    fun keepsBothKeyOnlyParametersAndAnEmptyFragment() {
        val request = Request(url = "https://example.test/a#")
        request.url {
            queryParam {
                "aaa" to null
                "dfd" to null
            }
        }
        assertEquals("https://example.test/a?aaa&dfd#", request.url)
    }

    @Test
    fun distinguishesFlagsEmptyFieldsAndLiteralNull() {
        val request = Request()
        request.url {
            queryParam {
                +"start"
                "first" to null
                +"second"
                "empty" to ""
                "literal" to "null"
            }
        }
        assertEquals("http://localhost:8080?start&first&second&empty=&literal=null", request.url)
    }

    @Test
    fun encodesFormFieldsAndPreservesRepeatedNames() {
        val request = Request()
        request.body {
            form {
                "a&b" to "Müller + 100%="
                "tag" to "O'Reilly"
                "tag" to ""
            }
        }
        assertEquals("a%26b=M%C3%BCller+%2B+100%25%3D&tag=O%27Reilly&tag=", request.body)
    }

    @Test
    fun replacesOrClearsTheWholeQueryWithoutChangingOtherUrlParts() {
        val request = Request(url = "https://example.test/a%2Fb?old=1#title")
        request.url { replaceQuery { "tags" to listOf("A&B", "a,b") } }
        assertEquals("https://example.test/a%2Fb?tags=A%26B,a%2Cb#title", request.url)
        request.url { replaceQuery {} }
        assertEquals("https://example.test/a%2Fb#title", request.url)
    }

    @Test
    fun rejectsNonFiniteNumbersInJson() {
        assertFailsWith<IllegalArgumentException> { Request().body { json { "a" to Double.NaN } } }
        assertFailsWith<IllegalArgumentException> { Request().body { json { "b" to listOf(Float.POSITIVE_INFINITY) } } }
    }

    @Test
    fun rawBodiesPassThroughUnchanged() {
        val request = Request()
        val raw = """{"name":"a\"b"}"""
        request.body { json(raw) }
        assertEquals(raw, request.body)
        request.body { form("a=q%26b+%2B") }
        assertEquals("a=q%26b+%2B", request.body)
    }
}
