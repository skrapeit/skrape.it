package it.skrape.cli

import kotlinx.serialization.json.*
import kotlin.time.Instant

private val identity = Regex("[A-Za-z0-9][A-Za-z0-9._+-]{0,63}")
private val publicUrl = Regex("""https?://[A-Za-z0-9.-]+(:[0-9]+)?/[^?#\s;]*""")
private val handoffKeys = setOf(
    "handoffVersion", "kind", "renderer", "rendererVersion", "finalUrl", "status",
    "capturedAt", "upstreamExit", "complete", "sha256",
)

/** Bind the host's public metadata to the bytes it actually supplied. Never resolve a URL here. */
internal fun JsonObject.validateHandoff(): String? {
    fun reject(key: String): Nothing = throw ReplayFailure("INVALID_INPUT", "/$key")
    fun optional(key: String): String? {
        val value = this[key] as? JsonPrimitive ?: reject(key)
        if (value == JsonNull) return null
        return value.takeIf { it.isString }?.content ?: reject(key)
    }
    handoffKeys.firstOrNull { it !in this }?.let(::reject)
    // Unknown keys can contain private text. Point to the containing object instead of echoing them.
    if (size != handoffKeys.size) throw ReplayFailure("INVALID_INPUT")
    if (this["kind"] != JsonPrimitive("supplied")) reject("kind")
    if (this["handoffVersion"].countAt("/handoffVersion") != 1L) {
        throw ReplayFailure("UNSUPPORTED_VERSION", "/handoffVersion")
    }
    if (this["upstreamExit"].countAt("/upstreamExit") != 0L) reject("upstreamExit")
    if (this["complete"] != JsonPrimitive(true)) reject("complete")
    if (this["status"] != JsonNull && this["status"].countAt("/status") != 200L) reject("status")
    optional("capturedAt")?.let { if (Instant.parseOrNull(it) == null) reject("capturedAt") }
    for (field in listOf("renderer", "rendererVersion")) {
        optional(field)?.let { if (!identity.matches(it)) reject(field) }
    }
    if (this["renderer"] == JsonNull && this["rendererVersion"] != JsonNull) reject("rendererVersion")
    if (optional("sha256")?.matches(Regex("[0-9a-f]{64}")) != true) reject("sha256")
    return optional("finalUrl")?.also {
        if (!it.safeBase() || !publicUrl.matches(it)) throw ReplayFailure("DENIED", "/finalUrl")
    }
}
