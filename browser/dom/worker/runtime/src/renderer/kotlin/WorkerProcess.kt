@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.script.runtime

import it.skrape.script.nativeapi.*
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlin.system.exitProcess

public fun isolate() {
    if (skrape_lockdown() != 1) exitProcess(71)
}

public fun readBytes(length: Int): ByteArray = ByteArray(length).also { bytes ->
    if (length > 0) bytes.usePinned { require(skrape_read(it.addressOf(0), length) == length) }
}

public fun sendBytes(bytes: ByteArray) {
    if (bytes.isNotEmpty()) bytes.usePinned { check(skrape_send(it.addressOf(0), bytes.size) == 1) }
}
