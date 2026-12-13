package it.skrape.browserpoc

import it.skrape.browser.BrowserBackend
import it.skrape.browser.BrowserRequest
import it.skrape.browser.BrowserSnapshot
import it.skrape.browser.BrowserStep
import it.skrape.browser.BrowserTimeout
import it.skrape.browser.Key
import it.skrape.browser.Navigation
import it.skrape.browser.validate
import it.skrape.fetcher.AsyncFetcher
import it.skrape.fetcher.Method
import it.skrape.fetcher.Request
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

class RemoteBackend(private val endpoint: String) : BrowserBackend {
    override suspend fun render(request: BrowserRequest): BrowserSnapshot {
        request.validate()
        val response = AsyncFetcher.fetch(
            Request(
                url = endpoint,
                method = Method.POST,
                body = request.encode().toString(),
                headers = mapOf("Content-Type" to "application/json"),
                timeout = (request.timeoutMillis.toLong() + 1_000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            ),
        )
        if (response.responseStatus.code == 504) throw BrowserTimeout("Remote browser timed out")
        check(response.responseStatus.code == 200) { "Remote renderer rejected the request: " + response.responseStatus.code }
        return Json.parseToJsonElement(response.responseBody).jsonObject.decodeSnapshot()
    }
}

internal fun BrowserRequest.encode(allowJavaScript: Boolean = false): JsonObject = buildJsonObject {
    put("url", url)
    put("timeout", timeoutMillis)
    put("steps", buildJsonArray {
        steps.forEach { step ->
            add(buildJsonObject {
                if (step is BrowserStep.Element) put("selector", step.selector)
                when (step) {
                    is BrowserStep.JavaScript -> {
                        if (!allowJavaScript) {
                            throw UnsupportedOperationException("The remote fixture renderer does not accept JavaScript actions")
                        }
                        put("type", "javascript")
                        put("expression", scriptExpression(step.source))
                    }
                    is BrowserStep.WaitFor -> put("type", "wait")
                    is BrowserStep.Click -> put("type", "click")
                    is BrowserStep.Press -> {
                        put("type", "press")
                        put("key", step.key.name)
                    }
                    is BrowserStep.Fill -> {
                        put("type", "fill")
                        put("value", step.value)
                    }
                }
            })
        }
    })
}

internal fun JsonObject.decodeRequest(): BrowserRequest = BrowserRequest(
    getValue("url").jsonPrimitive.content,
    getValue("steps").jsonArray.map { element ->
        val step = element.jsonObject
        val type = step.getValue("type").jsonPrimitive.content
        if (type == "press") {
            BrowserStep.Press(Key.valueOf(step.getValue("key").jsonPrimitive.content))
        } else {
            val selector = step.getValue("selector").jsonPrimitive.content
            when (type) {
                "wait" -> BrowserStep.WaitFor(selector)
                "click" -> BrowserStep.Click(selector)
                "fill" -> BrowserStep.Fill(selector, step.getValue("value").jsonPrimitive.content)
                else -> throw IllegalArgumentException("Unknown browser step")
            }
        }
    },
    getValue("timeout").jsonPrimitive.int,
)

internal fun BrowserSnapshot.encode(): JsonObject = buildJsonObject {
    put("html", html)
    put("url", url)
    navigation?.let { metadata ->
        put("status", metadata.status)
        put("statusText", metadata.statusText)
        metadata.responseUrl?.let { put("responseUrl", it) }
        put("headers", buildJsonArray {
            metadata.headers.forEach { (name, value) ->
                add(buildJsonArray {
                    add(JsonPrimitive(name))
                    add(JsonPrimitive(value))
                })
            }
        })
    }
}

private fun JsonObject.decodeSnapshot(): BrowserSnapshot {
    val navigation = get("status")?.jsonPrimitive?.int?.let { status ->
        Navigation(
            status,
            getValue("statusText").jsonPrimitive.content,
            getValue("headers").jsonArray.map { header ->
                val (name, value) = header.jsonArray
                name.jsonPrimitive.content to value.jsonPrimitive.content
            },
            responseUrl = get("responseUrl")?.jsonPrimitive?.content,
        )
    }
    return BrowserSnapshot(getValue("html").jsonPrimitive.content, getValue("url").jsonPrimitive.content, navigation)
}
