package it.skrape.fetcher

import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.http.ContentType as HttpContentType

internal fun Request.toHttpRequest(): HttpRequestBuilder = HttpRequestBuilder().also { builder ->
    builder.method = HttpMethod.parse(method.name)
    builder.url(url)
    builder.url.preserveQueryOrder(url)
    headers.forEach { [name, value] ->
        if (body == null || !name.equals(HttpHeaders.ContentType, ignoreCase = true)) {
            builder.headers.append(name, value)
        }
    }
    builder.headers {
        if (!contains(HttpHeaders.UserAgent)) append(HttpHeaders.UserAgent, userAgent)
        authentication?.let {
            if (!contains(HttpHeaders.Authorization)) append(HttpHeaders.Authorization, it.toHeaderValue())
        }
    }
    cookies.forEach { [name, value] -> builder.cookie(name, value) }
    body?.let {
        val type = headers.entries.firstOrNull { header ->
            header.key.equals(HttpHeaders.ContentType, ignoreCase = true)
        }?.value?.let(HttpContentType::parse) ?: HttpContentType.Text.Plain
        builder.setBody(TextContent(it, type))
    }
    builder.timeout {
        requestTimeoutMillis = requestTimeoutMillis(timeout).toLong()
    }
}

private fun URLBuilder.preserveQueryOrder(original: String) {
    val query = original.substringBefore('#').substringAfter('?', "")
    if ('&' !in query || query.any { it <= ' ' } || query == build().encodedQuery) return

    // Ktor groups values by key and drops repeated flags. Pass the already encoded
    // query as a single valueless entry only when Ktor cannot round-trip it.
    encodedParameters.clear()
    encodedParameters.appendAll(query, emptyList())
}

internal suspend fun HttpResponse.toSkrapeResponse(responseUrl: Url = request.url): SkrapeResponse = SkrapeResponse(
    responseBody = bodyAsText(),
    responseStatus = SkrapeResponse.Status(status.value, status.description),
    contentType = contentType()?.toString()?.replace(" ", ""),
    headers = headers.entries().associate { [name, values] -> name to values },
    cookies = headers.getAll(HttpHeaders.SetCookie).orEmpty().mapNotNull { it.toCookie(responseUrl.host) },
    baseUri = responseUrl.toString(),
)
