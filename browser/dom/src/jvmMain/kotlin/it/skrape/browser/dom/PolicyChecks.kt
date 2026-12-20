package it.skrape.browser.dom

import java.security.MessageDigest
import java.util.Base64

/** Use the JVM's digest implementation for CSP hashes and subresource integrity. */
private class Digests(private val bytes: ByteArray) {
    private val cache = mutableMapOf<String, ByteArray>()

    fun matches(token: String): Boolean {
        val hash = token.removeSurrounding("'")
        val algorithm = hash.substringBefore('-').lowercase()
        if (algorithm !in algorithms) return false
        val expected = hash.substringAfter('-', "").substringBefore('?').replace('-', '+').replace('_', '/')
        val decoded = try {
            Base64.getDecoder().decode(expected)
        } catch (_: IllegalArgumentException) {
            null
        }
        val actual = cache.getOrPut(algorithm) {
            MessageDigest.getInstance("SHA-" + algorithm.drop(3)).digest(bytes)
        }
        return decoded != null && MessageDigest.isEqual(actual, decoded)
    }

    companion object {
        val algorithms = listOf("sha512", "sha384", "sha256")
    }
}

internal fun DocumentResponse.intact(integrity: String): Boolean {
    if (integrity.isEmpty()) return true
    val hashes = integrity.split(Regex("""\s+"""))
    val strongest = Digests.algorithms.firstOrNull { name -> hashes.any { it.startsWith("$name-") } }
    val digests = Digests(binaryBody ?: response.body.encodeToByteArray())
    return strongest != null && hashes.any { it.startsWith("$strongest-") && digests.matches(it) }
}

internal fun ContentPolicy.check(operation: String, payload: String): String {
    return when (operation) {
        "meta" -> {
            add(payload, meta = true)
            flags()
        }
        "base-uri", "form-action" -> if (allowsUrl(operation, payload)) "1" else ""
        else -> inlineCheck(operation, payload)
    }
}

private fun ContentPolicy.inlineCheck(operation: String, payload: String): String {
    val nonce = payload.substringBefore('\n')
    val text = payload.substringAfter('\n')
    val hashes by lazy { Digests(text.encodeToByteArray()) }
    return if (allowsInline(operation, nonce) { hashes.matches(it) }) "1" else ""
}
