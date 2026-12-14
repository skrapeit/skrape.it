package it.skrape.fetcher

import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo

class SkrapeResponseTest {

    private val aValidResult = SkrapeResponse(
            headers = mapOf("X-Foo" to listOf("bar", "baz"), "x-foo" to listOf("qux")),
            responseBody = "",
            responseStatus = SkrapeResponse.Status(0, ""),
            contentType = "foo",
            cookies = listOfNotNull(
                    "foo=bar".toCookie("skrape.it"),
                    "fizz=buzz".toCookie("google.com")
            )
    )

    @Test
    fun `can get cookies from result header as lambda`() {
        aValidResult.cookies {
            expectThat(this.size).isEqualTo(2)
        }
    }

    @Test
    fun `can get all values or the first value regardless of header name casing`() {
        expectThat(aValidResult.httpHeaderValues("x-foo")).isEqualTo(listOf("bar", "baz", "qux"))
        expectThat(aValidResult.httpHeader("x-foo")).isEqualTo("bar")
        expectThat(aValidResult.httpHeaderValues("missing")).isEqualTo(emptyList())
    }

//    @Test
//    fun `can get cookie by invoked cookie name`() {
//        val first = aValidResult.cookies {
//            "fizz" {
//                expectThat(this).isEqualTo("buzz")
//            }
//        }
//    }
}
