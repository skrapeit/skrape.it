package it.skrape.fetcher

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEqualTo
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.nio.charset.StandardCharsets.UTF_8

class RequestEncodingContractTest {
    @Test
    fun queryAndFormRoundTripThroughAnHttpServer() = withEchoServer { endpoint ->
        val value = "Müller & + = %"
        val result = skrape {
            request {
                url = endpoint
                method = Method.POST
                url {
                    queryParam {
                        "a&b" to value
                        "tag" to "one"
                        +"preview"
                        "tag" to "two"
                    }
                }
                body {
                    form {
                        "a&b" to value
                        "tag" to "one"
                        "tag" to "two"
                    }
                }
            }
            response { this }
        }
        val fields = listOf("a&b" to value, "tag" to "one", "tag" to "two")
        expectThat(decode(result.responseBody)).isEqualTo(fields)
        val query = decode(requireNotNull(result.httpHeader("X-Query")))
        expectThat(query).isEqualTo(listOf("a&b" to value, "tag" to "one", "preview" to null, "tag" to "two"))
        expectThat(result.httpHeader("X-Type")).isEqualTo("application/x-www-form-urlencoded")
    }

    @Test
    fun preservesRawValuesAndRepeatedFlags() = withEchoServer { endpoint ->
        val encoded = "a=one%26two&b=%2B+%25"
        val result = skrape {
            request {
                url = endpoint + "?flag&a=one%26two&flag"
                method = Method.POST
                body { form(encoded) }
            }
            response { this }
        }
        expectThat(result.httpHeader("X-Query")).isEqualTo("flag&a=one%26two&flag")
        expectThat(result.responseBody).isEqualTo(encoded)
    }

    @Test
    fun jsonReachesTheServerWithEscapedQuotesAndOriginalUnicode() = withEchoServer { endpoint ->
        val result = skrape {
            request {
                url = endpoint
                method = Method.POST
                body { json { "name" to "Lena \"L\" Müller" } }
            }
            response { this }
        }
        expectThat(result.httpHeader("X-Type")).isEqualTo("application/json")
        expectThat(result.responseBody).isEqualTo("""{"name":"Lena \"L\" Müller"}""")
    }

    private fun decode(encoded: String) = encoded.split("&").map { field ->
        val parts = field.split("=", limit = 2)
        URLDecoder.decode(parts.first(), UTF_8) to parts.getOrNull(1)?.let { URLDecoder.decode(it, UTF_8) }
    }

    private fun withEchoServer(test: suspend (String) -> Unit) = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val bytes = exchange.requestBody.readBytes()
            exchange.responseHeaders.add("Content-Type", "text/plain; charset=UTF-8")
            exchange.responseHeaders.add("X-Query", exchange.requestURI.rawQuery.orEmpty())
            val type = exchange.requestHeaders.getFirst("Content-Type").substringBefore(';')
            exchange.responseHeaders.add("X-Type", type)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            test("http://127.0.0.1:" + server.address.port + "/")
        } finally {
            server.stop(0)
        }
    }
}
