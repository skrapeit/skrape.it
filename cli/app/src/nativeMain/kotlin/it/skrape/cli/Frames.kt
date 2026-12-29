@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import kotlinx.cinterop.*
import platform.posix.*

// Discard an oversized line through its delimiter. Never reinterpret its suffix as another call.
internal actual fun readFrames(consume: (String?) -> Unit) {
    val chunk = ByteArray(8192)
    val frame = ByteArray(DEFINITION_BYTES)
    var length = 0
    while (true) {
        val count = chunk.usePinned { read(STDIN_FILENO, it.addressOf(0), chunk.size.toULong()) }
        if (count < 0 && errno == EINTR) continue
        if (count < 0) throw InputFailure(InputError.DENIED)
        if (count == 0L) {
            if (length != 0) consume(null)
            return
        }
        for (index in 0 until count.toInt()) {
            val byte = chunk[index]
            if (byte == '\n'.code.toByte()) {
                val message = try {
                    if (length <= frame.size) frame.decodeToString(endIndex = length, throwOnInvalidSequence = true) else null
                } catch (_: CharacterCodingException) {
                    null
                }
                consume(message)
                length = 0
            } else if (length <= frame.size) {
                if (length < frame.size) frame[length] = byte
                length++
            }
        }
    }
}
