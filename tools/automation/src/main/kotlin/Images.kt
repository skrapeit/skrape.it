import java.io.File

private val hex = HexFormat { bytes { bytePrefix = "\\x" } }

internal fun images() = workerJar(repository).use { jar ->
    val root = File("cli/build/dom")
    for (target in cliTargets) {
        val bytes = jar.worker(target)
        val digest = bytes.digest()
        for (layout in listOf("companion", "embedded")) {
            val directory = root.resolve("$layout/$target").apply { mkdirs() }
            val embedded = layout == "embedded"
            directory.resolve("image.h").bufferedWriter().use { out ->
                out.appendLine("#define CLI_DIGEST \"$digest\"")
                out.appendLine("#define CLI_LENGTH ${bytes.size}")
                out.appendLine("#define CLI_EMBEDDED ${if (embedded) 1 else 0}")
                if (embedded) {
                    out.appendLine("static const unsigned char cli_image[] =")
                    for (start in bytes.indices step 256) {
                        out.appendLine("\"" + bytes.toHexString(start, minOf(start + 256, bytes.size), hex) + "\"")
                    }
                    out.appendLine(";")
                }
            }
        }
        val payload = root.resolve("payload/$target").apply { mkdirs() }
        payload.resolve("skrape-worker").writeBytes(bytes)
        notices.forEach { payload.resolve(it).writeBytes(jar.resource(it)) }
    }
}
