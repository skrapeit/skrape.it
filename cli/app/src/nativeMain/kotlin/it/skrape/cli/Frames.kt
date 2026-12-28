@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import kotlinx.cinterop.*
import platform.posix.*

// Discard an oversized line through its delimiter. Never reinterpret its suffix as another call.
internal actual fun readFrames(consume: (String?) -> Unit) {
    val input = FrameReader()
    while (!input.closed) {
        val frame = input.next()
        if (!input.closed) consume(frame)
    }
}

internal class FrameReader {
    private val chunk = ByteArray(8192)
    private val frame = ByteArray(DEFINITION_BYTES)
    private var start = 0
    private var end = 0
    var closed = false
        private set

    fun next(beforeRead: () -> Unit = {}): String? {
        var length = 0
        while (true) {
            if (start == end) {
                beforeRead()
                val count = chunk.usePinned { read(STDIN_FILENO, it.addressOf(0), chunk.size.toULong()) }
                if (count < 0 && errno == EINTR) continue
                if (count < 0) throw InputFailure(InputError.DENIED)
                if (count == 0L) {
                    closed = length == 0
                    return null
                }
                start = 0
                end = count.toInt()
            }
            val byte = chunk[start++]
            if (byte == '\n'.code.toByte()) {
                return try {
                    if (length <= frame.size) frame.decodeToString(endIndex = length, throwOnInvalidSequence = true) else null
                } catch (_: CharacterCodingException) {
                    null
                }
            }
            if (length < frame.size) frame[length] = byte
            if (length <= frame.size) length++
        }
    }
}
