package it.skrape.internal.parser

internal class StringCache {
    // Per-reader short-string cache. A collision replaces one entry.
    private var ascii = arrayOfNulls<String>(ASCII_SIZE)
    private var entries = arrayOfNulls<String>(STRING_CACHE_SIZE)

    fun slice(charBuf: CharSequence, start: Int, end: Int): String {
        val length = end - start
        return when {
            length == 0 -> ""
            length > MAX_CACHED_LENGTH -> charBuf.substring(start, end)
            else -> lookup(charBuf, start, end, length)
        }
    }

    private fun lookup(input: CharSequence, start: Int, end: Int, length: Int): String {

        val first = input[start]
        if (length == 1 && first.code < ASCII_SIZE) {
            return ascii[first.code] ?: first.toString().also { ascii[first.code] = it }
        }
        // Sampling keeps lookup constant time. A hit still requires full equality.
        val hash = ((length * HASH_MULTIPLIER + first.code) * HASH_MULTIPLIER +
            input[start + length / 2].code) * HASH_MULTIPLIER + input[end - 1].code
        val slot = hash and (STRING_CACHE_SIZE - 1)
        val cached = entries[slot]
        return if (cached != null && cached.length == length && input.matchesAt(start, cached)) {
            cached
        } else {
            input.substring(start, end).also { entries[slot] = it }
        }
    }

    private fun CharSequence.matchesAt(start: Int, expected: String): Boolean {
        for (i in expected.indices) if (this[start + i] != expected[i]) return false
        return true
    }

    fun clear() {
        ascii = emptyArray()
        entries = emptyArray()
    }

    private companion object {
        private const val ASCII_SIZE = 128
        private const val HASH_MULTIPLIER = 31
        private const val STRING_CACHE_SIZE = 1024
        private const val MAX_CACHED_LENGTH = 12
    }
}
