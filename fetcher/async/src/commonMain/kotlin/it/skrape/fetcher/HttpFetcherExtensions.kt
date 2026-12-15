package it.skrape.fetcher

import io.ktor.client.plugins.timeout
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.http.content.TextContent
import io.ktor.http.ContentType as HttpContentType

internal fun Request.toHttpRequest(): HttpRequestBuilder {
    val request = this
    return HttpRequestBuilder().apply {
        method = HttpMethod.parse(request.method.name)
        url(request.url)
        url.preserveQueryOrder(request.url)
        headers {
            request.headers.forEach { [name, value] ->
                if (request.body == null || !name.equals(HttpHeaders.ContentType, ignoreCase = true)) {
                    append(name, value)
                }
            }
            if (!contains(HttpHeaders.UserAgent)) append(HttpHeaders.UserAgent, request.userAgent)
            request.authentication?.let {
                if (!contains(HttpHeaders.Authorization)) append(HttpHeaders.Authorization, it.toHeaderValue())
            }
        }
        request.cookies.forEach { [name, value] -> cookie(name, value) }
        request.body?.let {
            val type = request.headers.entries.firstOrNull { header ->
                header.key.equals(HttpHeaders.ContentType, ignoreCase = true)
            }?.value?.let(HttpContentType::parse) ?: HttpContentType.Text.Plain
            setBody(TextContent(it, type))
        }
        timeout {
            requestTimeoutMillis = requestTimeoutMillis(request.timeout).toLong()
        }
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
