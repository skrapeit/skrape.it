package it.skrape.fetcher

import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class SkrapeResponseTest {

    private val aValidResult = SkrapeResponse(
            headers = mapOf("X-Foo" to listOf("bar", "baz"), "x-foo" to listOf("qux")),
            body = "",
            status = SkrapeResponse.Status(0, ""),
            contentType = "foo",
            cookies = listOfNotNull(
                    "foo=bar".toCookie("skrape.it"),
                    "fizz=buzz".toCookie("google.com")
            )
    )

    @Test
    fun `can read the response cookies`() {
        expectThat(aValidResult.cookies.size).isEqualTo(2)
    }

    @Test
    fun `can get all values or the first value regardless of header name casing`() {
        expectThat(aValidResult.headerValues("x-foo")).isEqualTo(listOf("bar", "baz", "qux"))
        expectThat(aValidResult.header("x-foo")).isEqualTo("bar")
        expectThat(aValidResult.headerValues("missing")).isEqualTo(emptyList())
    }
}
