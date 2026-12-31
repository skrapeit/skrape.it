@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.posix.STDOUT_FILENO
import platform.posix.sleep
import platform.posix.write

// Test-only executable. A valid handshake followed by a frame larger than any
// permitted response. Stay alive so a timeout or early EOF cannot pass as a frame rejection.
fun main() {
    val reply = byteArrayOf(0, 0, 0, 12) + "skrape-dom/1".encodeToByteArray() + byteArrayOf(127, -1, -1, -1)
    reply.usePinned {
        check(write(STDOUT_FILENO, it.addressOf(0), reply.size.toULong()) == reply.size.toLong())
    }
    sleep(20u)
}
