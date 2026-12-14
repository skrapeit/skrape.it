package it.skrape.ktor

import io.ktor.client.request.get
import io.ktor.http.ContentType
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.testing.testApplication
import it.skrape.selects.html5.body
import it.skrape.selects.html5.h1
import it.skrape.selects.html5.li
import org.junit.jupiter.api.Test
import strikt.api.expectThat
import strikt.assertions.isEmpty
import strikt.assertions.isEqualTo
import strikt.assertions.isNotEmpty
import strikt.assertions.isNull

internal class KtorExtensionTest {

    private val aValidHtmlString = """
        <html>
            <head>
                <title>i'm the title</title>
            </head>
            <body>
                <h1>headline</h1>
                <ul>
                    <li>item1</li>
                    <li>item2</li>
                    <li>item3</li>
                </ul>
            </body>
        </html>
    """.trimIndent()

    @Test
    fun `can parse and check a response from the Ktor test client`() = testApplication {
        application {
            routing {
                get("/") { call.respondText(aValidHtmlString, ContentType.Text.Html) }
            }
        }
        val response = client.get("/")

        response.expectHtml {
            expectThat(titleText).isEqualTo("i'm the title")

            body {
                findAll { expectThat(this).isNotEmpty() }
            }

            h1 {
                findFirst {
                    expectThat(text).isEqualTo("headline")
                }
            }

            li {
                findAll {
                    expectThat(size).isEqualTo(3)
                }
            }

            ".not-existing" {
                expectThat(findFirstOrNull()).isNull()
                findAll {
                    expectThat(this).isEmpty()
                }
            }
        }
    }
}
