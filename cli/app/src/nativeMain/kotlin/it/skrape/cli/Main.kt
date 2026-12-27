package it.skrape.cli

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.posix.EINTR
import platform.posix.STDIN_FILENO
import platform.posix.errno
import platform.posix.read
import kotlin.system.exitProcess

private const val MAX_BYTES = 64 * 1024

@OptIn(ExperimentalForeignApi::class)
private fun readFixture(): String? {
    val bytes = ByteArray(MAX_BYTES + 1)
    var length = 0
    bytes.usePinned { buffer ->
        while (length < bytes.size) {
            val count = read(STDIN_FILENO, buffer.addressOf(length), (bytes.size - length).toULong())
            when {
                count > 0 -> length += count.toInt()
                count == 0L -> break
                errno != EINTR -> return null
            }
        }
    }
    if (length > MAX_BYTES) return null
    return try {
        bytes.decodeToString(endIndex = length, throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        null
    }
}

fun main() {
    val html = readFixture() ?: exitProcess(1)
    println(offerPrice(html) ?: exitProcess(1))
}
