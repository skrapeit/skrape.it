package it.skrape.cli

import kotlinx.serialization.json.JsonObject

internal const val REQUEST_LIMIT = 5
internal const val HTTP_SECONDS = 20
internal const val RESPONSE_BYTES = 4 * 1024 * 1024

internal sealed interface Capture {
    val metadata: JsonObject

    class Page(val html: String, val base: String, override val metadata: JsonObject) : Capture
    class Failure(val code: String, override val metadata: JsonObject) : Capture
}

internal expect val networkEnabled: Boolean
internal expect fun listingPage(raw: String, millis: Long, bytes: Int): Capture?
internal expect fun acquire(raw: String): Capture?
