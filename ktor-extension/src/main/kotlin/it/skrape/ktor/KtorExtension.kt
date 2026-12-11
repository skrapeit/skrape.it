package it.skrape.ktor

import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import it.skrape.core.htmlDocument
import it.skrape.selects.Doc

/**
 * Parse the response from a Ktor client, including the client provided by testApplication.
 */
public suspend fun HttpResponse.expectHtml(
    relaxed: Boolean = true,
    init: Doc.() -> Unit
): Doc = htmlDocument(bodyAsText(), baseUri = call.request.url.toString())
    .apply { this.relaxed = relaxed }
    .also(init)
