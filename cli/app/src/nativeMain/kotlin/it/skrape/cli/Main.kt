@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package it.skrape.cli

import it.skrape.cli.files.*
import kotlinx.cinterop.*
import platform.posix.*
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    // Surface write failures even if the caller closes its pipe during the summary.
    signal(SIGPIPE, SIG_IGN)
    val status = try {
        execute(args)
    } catch (interrupted: Interrupted) {
        128 + interrupted.signal
    } catch (_: OutputFailure) {
        4
    }
    exitProcess(status)
}

// Keep the fixed #410 experiment separate from the CLI contract.
fun probe() {
    val html = try {
        readUtf8(STDIN_FILENO, 64 * 1024)
    } catch (_: InputFailure) {
        exitProcess(1)
    }
    println(offerPrice(html) ?: exitProcess(1))
}

internal actual fun readStdin(): String = readUtf8(STDIN_FILENO, DOCUMENT_BYTES)

internal actual fun readFile(path: String, limit: Int): String =
    readRegular(open(path, fileFlags), limit)

private val fileFlags = O_RDONLY or O_NOFOLLOW or O_NONBLOCK or O_CLOEXEC

internal actual fun withJobFiles(path: String, run: (String, (String, Int) -> String, (String) -> Unit) -> Int): Int {
    val directory = path.substringBeforeLast('/', ".").ifEmpty { "/" }
    val name = path.substringAfterLast('/')
    val root = open(directory, O_RDONLY or O_DIRECTORY or O_CLOEXEC)
    if (root < 0) failOpen()
    try {
        // Pin the caller's directory. Job references are validated single names.
        fun read(name: String, limit: Int) = readRegular(openLocal(root, name, fileFlags), limit, singleLink = true)
        return run(read(name, DEFINITION_BYTES), ::read) { reference ->
            if (safeReference(root, reference) == 0) throw InputFailure(InputError.DENIED)
        }
    } finally {
        close(root)
    }
}

private fun failOpen(): Nothing = throw InputFailure(
    if (errno == ENOENT) InputError.INPUT_MISSING else InputError.DENIED,
)

private fun readRegular(fd: Int, limit: Int, singleLink: Boolean = false): String {
    if (fd < 0) failOpen()
    try {
        memScoped {
            val info = alloc<stat>()
            if (fstat(fd, info.ptr) != 0 || info.st_mode.toInt() and S_IFMT != S_IFREG ||
                (singleLink && info.st_nlink.toLong() != 1L)) {
                throw InputFailure(InputError.DENIED)
            }
        }
        return readUtf8(fd, limit)
    } finally {
        close(fd)
    }
}

private fun readUtf8(fd: Int, limit: Int): String {
    val bytes = ByteArray(limit + 1)
    var length = 0
    bytes.usePinned { buffer ->
        while (length < bytes.size) {
            val count = read(fd, buffer.addressOf(length), (bytes.size - length).toULong())
            when {
                count > 0 -> length += count.toInt()
                count == 0L -> break
                errno != EINTR -> throw InputFailure(InputError.DENIED)
            }
        }
    }
    if (length > limit) throw InputFailure(InputError.INVALID_LIMIT)
    return try {
        bytes.decodeToString(endIndex = length, throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        throw InputFailure(InputError.INVALID_INPUT)
    }
}

internal actual fun writeText(text: String, error: Boolean) {
    val fd = if (error) STDERR_FILENO else STDOUT_FILENO
    sendBytes(fd, text)
}

private fun sendBytes(fd: Int, text: String) {
    val bytes = text.encodeToByteArray()
    bytes.usePinned { buffer ->
        var length = 0
        while (length < bytes.size) {
            val count = write(fd, buffer.addressOf(length), (bytes.size - length).toULong())
            when {
                count > 0 -> length += count.toInt()
                count == 0L || errno != EINTR -> throw OutputFailure()
            }
        }
    }
}

internal actual fun <T> directory(path: String, create: Boolean, block: (RunFiles) -> T): T {
    if (path.isBlank() || "://" in path) throw InputFailure(InputError.INVALID_INPUT)
    if (create && newFolder(path) != 0) {
        if (errno == EEXIST) throw SaveConflict()
        failOpen()
    }
    val fd = open(path, fileFlags or O_DIRECTORY)
    if (fd < 0) failOpen()
    try {
        return block(object : RunFiles {
            override fun read(name: String, limit: Int): String {
                if (!Job.validId(name)) throw InputFailure(InputError.DENIED)
                return readRegular(openLocal(fd, name, fileFlags), limit)
            }

            override fun write(name: String, value: String) {
                check(create && Job.validId(name))
                val output = newFile(fd, name)
                if (output < 0) throw OutputFailure()
                try {
                    sendBytes(output, value)
                } finally {
                    if (close(output) != 0) throw OutputFailure()
                }
            }
        })
    } finally {
        if (create) cancelFolder(fd, path)
        close(fd)
    }
}
