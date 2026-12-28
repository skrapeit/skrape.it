package it.skrape.browser.dom

import kotlin.io.encoding.Base64

/** Enforce the same CSP and SRI selection on both hosts. An unavailable digest never matches. */
internal class WorkerChecks(private val digest: (String, ByteArray) -> ByteArray?) {
    private class Digests(private val bytes: ByteArray, private val digest: (String, ByteArray) -> ByteArray?) {
        private val cache = mutableMapOf<String, ByteArray?>()

        fun matches(token: String): Boolean {
            val hash = token.removeSurrounding("'")
            val algorithm = hash.substringBefore('-').lowercase()
            if (algorithm !in algorithms) return false
            val expected = hash.substringAfter('-', "").substringBefore('?').replace('-', '+').replace('_', '/')
            val decoded = try {
                base64.decode(expected)
            } catch (_: IllegalArgumentException) {
                null
            }
            if (algorithm !in cache) cache[algorithm] = digest(algorithm, bytes)
            return decoded != null && decoded.contentEquals(cache[algorithm])
        }
    }

    fun intact(resource: DocumentResponse, integrity: String): Boolean {
        if (integrity.isEmpty()) return true
        val hashes = integrity.split(Regex("""\s+"""))
        val strongest = algorithms.firstOrNull { name -> hashes.any { it.startsWith("$name-") } }
        val digests = Digests(resource.binaryBody ?: resource.response.body.encodeToByteArray(), digest)
        return strongest != null && hashes.any { it.startsWith("$strongest-") && digests.matches(it) }
    }

    fun allowsInline(policy: ContentPolicy, operation: String, payload: String): Boolean {
        val nonce = payload.substringBefore('\n')
        val text = payload.substringAfter('\n')
        val hashes by lazy { Digests(text.encodeToByteArray(), digest) }
        return policy.allowsInline(operation, nonce) { hashes.matches(it) }
    }

    private companion object {
        val algorithms = listOf("sha512", "sha384", "sha256")
        val base64 = Base64.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)
    }
}
